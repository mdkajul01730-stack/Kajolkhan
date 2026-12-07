package com.example.ai

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val TAG = "AudioSegmentExtractor"
private const val MAX_INLINE_AUDIO_BYTES = 14 * 1024 * 1024 // Stay well under Gemini 20MB inline limit

data class ExtractedAudioSegment(
    val bytes: ByteArray,
    val mimeType: String,
    val segmentStartMs: Long,
    val segmentEndMs: Long
)

class AudioExtractionException(message: String, cause: Throwable? = null) : Exception(message, cause)

object AudioSegmentExtractor {

    suspend fun extractAudioWindow(
        context: Context,
        videoUri: Uri,
        startMs: Long,
        windowMs: Long = 60_000L
    ): ExtractedAudioSegment = withContext(Dispatchers.IO) {
        val scheme = videoUri.scheme?.lowercase().orEmpty()
        if (videoUri.toString().contains(".m3u8", ignoreCase = true) ||
            videoUri.toString().contains(".mpd", ignoreCase = true)
        ) {
            throw AudioExtractionException(
                "Adaptive HLS/DASH streams do not expose a single audio track for extraction. " +
                    "Load an .srt/.vtt subtitle file in Tracks to translate this stream, or play a local/MP4 video."
            )
        }

        val extractor = MediaExtractor()
        var pfd: android.os.ParcelFileDescriptor? = null

        try {
            if (scheme == "http" || scheme == "https") {
                extractor.setDataSource(videoUri.toString(), emptyMap())
            } else {
                pfd = context.contentResolver.openFileDescriptor(videoUri, "r")
                    ?: throw AudioExtractionException("Unable to open video file for audio extraction.")
                extractor.setDataSource(pfd.fileDescriptor)
            }

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    break
                }
            }

            if (audioTrackIndex == -1 || audioFormat == null) {
                throw AudioExtractionException(
                    "No audio track found in this video. You can still load an .srt/.vtt subtitle file to translate it."
                )
            }

            val sourceMime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            extractor.selectTrack(audioTrackIndex)

            // Fast zero-reencode path for AAC / Opus / Vorbis containers
            if (sourceMime == MediaFormat.MIMETYPE_AUDIO_AAC ||
                sourceMime == MediaFormat.MIMETYPE_AUDIO_OPUS ||
                sourceMime == MediaFormat.MIMETYPE_AUDIO_VORBIS
            ) {
                val muxed = tryMuxPassThrough(context, extractor, audioFormat, sourceMime, startMs, windowMs)
                if (muxed != null) return@withContext muxed
                // Reset track selection before falling back to universal PCM decode
                extractor.unselectTrack(audioTrackIndex)
                extractor.selectTrack(audioTrackIndex)
            }

            // Universal fallback: decode any audio codec (MP3, AC3, E-AC3, FLAC, PCM, etc.) to compact 16kHz Mono WAV
            decodeToCompactWav(extractor, audioFormat, sourceMime, startMs, windowMs)
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {
            }
            try {
                pfd?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun tryMuxPassThrough(
        context: Context,
        extractor: MediaExtractor,
        audioFormat: MediaFormat,
        sourceMime: String,
        startMs: Long,
        windowMs: Long
    ): ExtractedAudioSegment? {
        var muxer: MediaMuxer? = null
        val tempFile = File.createTempFile("bhashaplay_seg_", ".tmp", context.cacheDir)
        return try {
            val (outputFormat, outputMime) = when (sourceMime) {
                MediaFormat.MIMETYPE_AUDIO_OPUS,
                MediaFormat.MIMETYPE_AUDIO_VORBIS ->
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM to "audio/webm"
                else -> MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4 to "audio/mp4"
            }

            val startUs = startMs.coerceAtLeast(0L) * 1000L
            val endUs = startUs + windowMs * 1000L
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            muxer = MediaMuxer(tempFile.absolutePath, outputFormat)
            val muxTrackIndex = muxer.addTrack(audioFormat)
            muxer.start()

            val maxInputSize = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(64 * 1024, 512 * 1024)
            } else {
                256 * 1024
            }
            val buffer = ByteBuffer.allocate(maxInputSize)
            val bufferInfo = MediaCodec.BufferInfo()

            var firstSampleUs = -1L
            var lastSampleUs = startUs
            var writtenSamples = 0

            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = extractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) break

                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs > endUs) break

                if (sampleTimeUs >= startUs - 500_000L) {
                    if (firstSampleUs < 0L) firstSampleUs = sampleTimeUs
                    lastSampleUs = sampleTimeUs
                    bufferInfo.presentationTimeUs = (sampleTimeUs - firstSampleUs).coerceAtLeast(0L)
                    bufferInfo.flags = extractor.sampleFlags
                    muxer.writeSampleData(muxTrackIndex, buffer, bufferInfo)
                    writtenSamples++
                }
                extractor.advance()
                if (tempFile.length() > MAX_INLINE_AUDIO_BYTES) break
            }

            muxer.stop()
            muxer.release()
            muxer = null

            if (writtenSamples == 0 || !tempFile.exists() || tempFile.length() == 0L) {
                null
            } else {
                val bytes = tempFile.readBytes()
                val actualStart = if (firstSampleUs >= 0L) firstSampleUs / 1000L else startMs
                val actualEnd = (lastSampleUs / 1000L).coerceAtLeast(actualStart + 1000L)
                ExtractedAudioSegment(bytes, outputMime, actualStart, actualEnd)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Mux pass-through unavailable for $sourceMime, falling back to PCM decoder", e)
            null
        } finally {
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
            tempFile.delete()
        }
    }

    private fun decodeToCompactWav(
        extractor: MediaExtractor,
        audioFormat: MediaFormat,
        sourceMime: String,
        startMs: Long,
        windowMs: Long
    ): ExtractedAudioSegment {
        val decoder = try {
            MediaCodec.createDecoderByType(sourceMime)
        } catch (e: Exception) {
            throw AudioExtractionException(
                "Audio codec ($sourceMime) is not supported for AI extraction on this device.",
                e
            )
        }

        val startUs = startMs.coerceAtLeast(0L) * 1000L
        val endUs = startUs + windowMs * 1000L
        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

        val pcmOut = ByteArrayOutputStream()
        val targetSampleRate = 16_000
        var inputSampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        } else {
            44_100
        }
        var channelCount = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
            audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
        } else {
            2
        }
        var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

        var firstSampleUs = -1L
        var lastSampleUs = startUs

        try {
            decoder.configure(audioFormat, null, null, 0)
            decoder.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false
            var resamplePhase = 0.0

            while (!sawOutputEos) {
                if (!sawInputEos) {
                    val inIdx = decoder.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = extractor.readSampleData(inBuf, 0)
                        val sampleTime = extractor.sampleTime
                        if (sampleSize < 0 || sampleTime > endUs) {
                            decoder.queueInputBuffer(
                                inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            sawInputEos = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = decoder.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = decoder.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            inputSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }

                    outIdx >= 0 -> {
                        val outBuf = decoder.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0 && bufferInfo.presentationTimeUs >= startUs - 500_000L) {
                            if (firstSampleUs < 0L) firstSampleUs = bufferInfo.presentationTimeUs
                            lastSampleUs = bufferInfo.presentationTimeUs

                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)

                            resamplePhase = appendDownsampledMono16(
                                outBuf = outBuf,
                                byteSize = bufferInfo.size,
                                channelCount = channelCount,
                                pcmEncoding = pcmEncoding,
                                inputSampleRate = inputSampleRate,
                                targetSampleRate = targetSampleRate,
                                initialPhase = resamplePhase,
                                dest = pcmOut
                            )
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 ||
                            pcmOut.size() > MAX_INLINE_AUDIO_BYTES
                        ) {
                            sawOutputEos = true
                        }
                    }
                }
            }
        } finally {
            try {
                decoder.stop()
            } catch (_: Exception) {
            }
            try {
                decoder.release()
            } catch (_: Exception) {
            }
        }

        val pcmBytes = pcmOut.toByteArray()
        if (pcmBytes.isEmpty()) {
            throw AudioExtractionException("Reached end of video audio track.")
        }

        val wavBytes = wrapPcmWithWavHeader(pcmBytes, targetSampleRate, 1, 16)
        val actualStart = if (firstSampleUs >= 0L) firstSampleUs / 1000L else startMs
        val actualEnd = (lastSampleUs / 1000L).coerceAtLeast(actualStart + 1000L)
        return ExtractedAudioSegment(wavBytes, "audio/wav", actualStart, actualEnd)
    }

    private fun appendDownsampledMono16(
        outBuf: ByteBuffer,
        byteSize: Int,
        channelCount: Int,
        pcmEncoding: Int,
        inputSampleRate: Int,
        targetSampleRate: Int,
        initialPhase: Double,
        dest: ByteArrayOutputStream
    ): Double {
        val bytesPerSample = if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) 4 else 2
        val totalFrames = byteSize / (bytesPerSample * channelCount)
        if (totalFrames <= 0) return initialPhase

        val step = inputSampleRate.toDouble() / targetSampleRate.toDouble()
        var phase = initialPhase
        val outShortBuf = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN)

        for (frame in 0 until totalFrames) {
            var sum = 0f
            for (ch in 0 until channelCount) {
                val sample = if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                    (outBuf.getFloat() * 32767f).coerceIn(-32768f, 32767f)
                } else {
                    outBuf.getShort().toFloat()
                }
                sum += sample
            }
            if (frame.toDouble() >= phase) {
                val mono = (sum / channelCount).toInt().coerceIn(-32768, 32767).toShort()
                outShortBuf.clear()
                outShortBuf.putShort(mono)
                dest.write(outShortBuf.array(), 0, 2)
                phase += step
            }
        }
        return (phase - totalFrames).coerceAtLeast(0.0)
    }

    private fun wrapPcmWithWavHeader(
        pcmData: ByteArray,
        sampleRate: Int,
        channels: Int,
        bitsPerSample: Int
    ): ByteArray {
        val byteRate = sampleRate * channels * bitsPerSample / 8
        val blockAlign = channels * bitsPerSample / 8
        val totalDataLen = pcmData.size + 36
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(totalDataLen)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM chunk size
        header.putShort(1.toShort()) // AudioFormat = 1 (PCM)
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(blockAlign.toShort())
        header.putShort(bitsPerSample.toShort())
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmData.size)

        return ByteArray(44 + pcmData.size).apply {
            System.arraycopy(header.array(), 0, this, 0, 44)
            System.arraycopy(pcmData, 0, this, 44, pcmData.size)
        }
    }
}
