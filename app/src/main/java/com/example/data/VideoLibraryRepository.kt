package com.example.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.example.ai.DubbingLanguage
import com.example.ai.DubbedCue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private const val TAG = "VideoLibraryRepository"

class VideoLibraryRepository(
    private val context: Context,
    private val database: AppDatabase
) {
    private val videoDao = database.videoDao()
    private val dubCacheDao = database.dubCacheDao()

    fun observeVideos(): Flow<List<VideoItemEntity>> = videoDao.observeAll()

    suspend fun seedDemoShowcaseIfEmpty() = withContext(Dispatchers.IO) {
        val demoItems = listOf(
            VideoItemEntity(
                uri = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4",
                title = "For Bigger Blazes (Short Clip)",
                durationMs = 15_000L,
                resolution = "1280x720",
                isNetworkStream = true,
                isDemo = true,
                sourceLanguageHint = "English",
                addedAtMs = 3000L
            ),
            VideoItemEntity(
                uri = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4",
                title = "Tears of Steel (Sci-Fi Short Film)",
                durationMs = 734_000L,
                resolution = "1280x534",
                isNetworkStream = true,
                isDemo = true,
                sourceLanguageHint = "English",
                addedAtMs = 2000L
            ),
            VideoItemEntity(
                uri = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/WeAreGoingOnBullrun.mp4",
                title = "Bullrun Documentary Highlight",
                durationMs = 47_000L,
                resolution = "1280x720",
                isNetworkStream = true,
                isDemo = true,
                sourceLanguageHint = "English",
                addedAtMs = 1000L
            )
        )
        videoDao.insertAllIgnore(demoItems)
    }

    suspend fun addLocalVideo(uri: Uri): VideoItemEntity = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (e: Exception) {
            Log.d(TAG, "Persistable permission not granted (PhotoPicker temp URI), continuing: ${e.message}")
        }

        var displayName = "Local Video"
        var sizeBytes = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) {
                    displayName = cursor.getString(nameIdx)?.substringBeforeLast('.') ?: displayName
                }
                if (sizeIdx >= 0) {
                    sizeBytes = cursor.getLong(sizeIdx)
                }
            }
        }

        var durationMs = 0L
        var resolution = ""
        var thumbPath: String? = null
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            if (!w.isNullOrBlank() && !h.isNullOrBlank()) {
                resolution = "${w}x${h}"
            }
            val frame = retriever.getFrameAtTime(
                (durationMs * 1000L / 4L).coerceAtLeast(1_000_000L),
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            )
            if (frame != null) {
                thumbPath = saveThumbnail(uri.toString(), frame)
                frame.recycle()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Metadata extraction partial for $uri", e)
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }

        val entity = VideoItemEntity(
            uri = uri.toString(),
            title = displayName,
            durationMs = durationMs,
            sizeBytes = sizeBytes,
            resolution = resolution,
            isNetworkStream = false,
            isDemo = false,
            sourceLanguageHint = "Auto",
            thumbnailPath = thumbPath,
            addedAtMs = System.currentTimeMillis()
        )
        videoDao.upsert(entity)
        entity
    }

    suspend fun addNetworkStream(url: String, customTitle: String): VideoItemEntity = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        val inferredTitle = customTitle.trim().ifBlank {
            Uri.parse(cleanUrl).lastPathSegment?.substringBeforeLast('.')?.ifBlank { null }
                ?: "Network Stream"
        }
        val entity = VideoItemEntity(
            uri = cleanUrl,
            title = inferredTitle,
            durationMs = 0L,
            isNetworkStream = true,
            isDemo = false,
            sourceLanguageHint = "Auto",
            addedAtMs = System.currentTimeMillis()
        )
        videoDao.upsert(entity)
        entity
    }

    suspend fun getVideo(uri: String): VideoItemEntity? = videoDao.getByUri(uri)

    suspend fun savePlaybackProgress(uri: String, positionMs: Long, durationMs: Long) {
        videoDao.updateProgress(uri, positionMs.coerceAtLeast(0L), durationMs.coerceAtLeast(0L))
    }

    suspend fun removeVideo(uri: String) {
        videoDao.deleteByUri(uri)
    }

    suspend fun getCachedCues(videoUri: String, language: DubbingLanguage): List<DubbedCue> {
        return dubCacheDao.getAllCuesForVideo(videoUri, language.code).map {
            DubbedCue(
                startMs = it.startMs,
                endMs = it.endMs,
                originalText = it.originalText,
                translatedText = it.translatedText,
                detectedSourceLanguage = it.detectedSourceLanguage
            )
        }
    }

    suspend fun getCachedSegmentCues(
        videoUri: String,
        language: DubbingLanguage,
        segmentIndex: Int
    ): List<DubbedCue> {
        return dubCacheDao.getSegmentCues(videoUri, language.code, segmentIndex).map {
            DubbedCue(
                startMs = it.startMs,
                endMs = it.endMs,
                originalText = it.originalText,
                translatedText = it.translatedText,
                detectedSourceLanguage = it.detectedSourceLanguage
            )
        }
    }

    suspend fun cacheSegmentCues(
        videoUri: String,
        language: DubbingLanguage,
        segmentIndex: Int,
        cues: List<DubbedCue>
    ) {
        dubCacheDao.deleteSegment(videoUri, language.code, segmentIndex)
        if (cues.isNotEmpty()) {
            dubCacheDao.insertCues(
                cues.map {
                    CachedDubCueEntity(
                        videoUri = videoUri,
                        targetLanguageCode = language.code,
                        segmentIndex = segmentIndex,
                        startMs = it.startMs,
                        endMs = it.endMs,
                        originalText = it.originalText,
                        translatedText = it.translatedText,
                        detectedSourceLanguage = it.detectedSourceLanguage
                    )
                }
            )
            val existing = videoDao.getByUri(videoUri)
            if (existing != null) {
                val langSet = existing.cachedDubLanguages
                    .split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .toMutableSet()
                langSet.add(language.code)
                videoDao.updateCachedLanguages(videoUri, langSet.joinToString(","))
            }
        }
    }

    private fun saveThumbnail(key: String, bitmap: Bitmap): String? {
        return try {
            val dir = File(context.cacheDir, "thumbs").apply { mkdirs() }
            val file = File(dir, "thumb_${key.hashCode()}.jpg")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            file.absolutePath
        } catch (e: Exception) {
            Log.w(TAG, "Could not save thumbnail", e)
            null
        }
    }
}
