package com.example.ai

import android.util.Log
import com.example.data.RawSubtitleCue
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "GeminiTranslationRepo"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

data class DubbedCue(
    val startMs: Long,
    val endMs: Long,
    val originalText: String,
    val translatedText: String,
    val detectedSourceLanguage: String
)

class GeminiTranslationRepository {

    private val audioTranslationSchema = Schema.obj(
        properties = mapOf(
            "detectedSourceLanguage" to Schema.string(
                description = "Primary language spoken in this audio clip, e.g. English, Hindi, Japanese, Korean"
            ),
            "cues" to Schema.array(
                description = "Chronological spoken dialogue lines translated into the target language",
                items = Schema.obj(
                    properties = mapOf(
                        "startOffsetSec" to Schema.double(
                            description = "Start time in seconds from the beginning of this audio clip (0.0 to 60.0)"
                        ),
                        "endOffsetSec" to Schema.double(
                            description = "End time in seconds from the beginning of this audio clip"
                        ),
                        "originalText" to Schema.string(
                            description = "Transcribed original spoken sentence"
                        ),
                        "translatedText" to Schema.string(
                            description = "Natural conversational translation in the requested target language script"
                        )
                    )
                )
            )
        )
    )

    private val subtitleTranslationSchema = Schema.obj(
        properties = mapOf(
            "detectedSourceLanguage" to Schema.string(
                description = "Source language of the input subtitles"
            ),
            "translations" to Schema.array(
                description = "Translated subtitle entries matching the input indices",
                items = Schema.obj(
                    properties = mapOf(
                        "index" to Schema.integer(description = "Zero-based index of the subtitle line"),
                        "translatedText" to Schema.string(
                            description = "Natural conversational translation in the target language script"
                        )
                    )
                )
            )
        )
    )

    private fun createStructuredModel(
        modelName: String,
        level: ThinkingLevel,
        schema: Schema,
        maxTokens: Int = 8192
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            responseMimeType = "application/json"
            responseSchema = schema
            maxOutputTokens = maxTokens
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        }
    )

    private val primaryAudioModel by lazy {
        createStructuredModel("gemini-4-hydrogen", ThinkingLevel.LOW, audioTranslationSchema)
    }

    private val fallbackAudioModel by lazy {
        createStructuredModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, audioTranslationSchema)
    }

    private val primarySubtitleModel by lazy {
        createStructuredModel("gemini-4-hydrogen", ThinkingLevel.LOW, subtitleTranslationSchema)
    }

    private val fallbackSubtitleModel by lazy {
        createStructuredModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, subtitleTranslationSchema)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient failure; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun translateAudioSegment(
        segment: ExtractedAudioSegment,
        targetLanguage: DubbingLanguage
    ): List<DubbedCue> {
        val promptContent = content {
            inlineData(segment.bytes, segment.mimeType)
            text(
                """
                Listen carefully to the spoken dialogue in this video audio segment.
                Transcribe every spoken phrase with accurate startOffsetSec and endOffsetSec timestamps relative to the start of this audio clip (0.0s).
                Translate every phrase naturally and idiomatically into ${targetLanguage.englishName} (${targetLanguage.nativeLabel}) using native ${targetLanguage.englishName} script so it sounds great when spoken aloud as a movie dub.
                Keep each translated line concise so voice-over dubbing fits within the scene timing.
                If there is only music or silence with no speech, return an empty cues array.
                """.trimIndent()
            )
        }

        val jsonString = runWithFallback(
            primary = primaryAudioModel,
            fallback = fallbackAudioModel
        ) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(promptContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI model returned an empty translation response.")
        }

        val json = JSONObject(jsonString)
        val detectedLang = json.optString("detectedSourceLanguage", "Unknown")
        val cuesArray = json.optJSONArray("cues") ?: return emptyList()
        val results = mutableListOf<DubbedCue>()

        for (i in 0 until cuesArray.length()) {
            val item = cuesArray.getJSONObject(i)
            val startSec = item.optDouble("startOffsetSec", 0.0).coerceAtLeast(0.0)
            val endSec = item.optDouble("endOffsetSec", startSec + 2.0).coerceAtLeast(startSec + 0.5)
            val originalText = item.optString("originalText", "").trim()
            val translatedText = item.optString("translatedText", "").trim()
            if (translatedText.isNotEmpty()) {
                val absStartMs = segment.segmentStartMs + (startSec * 1000.0).toLong()
                val absEndMs = segment.segmentStartMs + (endSec * 1000.0).toLong()
                results.add(
                    DubbedCue(
                        startMs = absStartMs,
                        endMs = absEndMs,
                        originalText = originalText,
                        translatedText = translatedText,
                        detectedSourceLanguage = detectedLang
                    )
                )
            }
        }
        return results.sortedBy { it.startMs }
    }

    suspend fun translateSubtitleBatch(
        cues: List<RawSubtitleCue>,
        targetLanguage: DubbingLanguage
    ): List<DubbedCue> {
        if (cues.isEmpty()) return emptyList()

        val results = mutableListOf<DubbedCue>()
        val chunkSize = 40
        for (offset in cues.indices step chunkSize) {
            currentCoroutineContext().ensureActive()
            val slice = cues.subList(offset, (offset + chunkSize).coerceAtMost(cues.size))
            val numberedLines = slice.mapIndexed { idx, cue ->
                "$idx: ${cue.text}"
            }.joinToString("\n")

            val prompt = """
                Translate the following numbered video dialogue lines naturally into ${targetLanguage.englishName} (${targetLanguage.nativeLabel}) in native ${targetLanguage.englishName} script, keeping the conversational tone suitable for movie dubbing and subtitles.
                Lines:
                $numberedLines
            """.trimIndent()

            val jsonString = runWithFallback(
                primary = primarySubtitleModel,
                fallback = fallbackSubtitleModel
            ) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                buffer.toString()
            }

            if (jsonString.isBlank()) {
                throw IllegalStateException("AI model returned empty subtitle translation.")
            }

            val json = JSONObject(jsonString)
            val detectedLang = json.optString("detectedSourceLanguage", "Unknown")
            val translations = json.optJSONArray("translations")
            val translatedMap = mutableMapOf<Int, String>()
            if (translations != null) {
                for (i in 0 until translations.length()) {
                    val obj = translations.getJSONObject(i)
                    val idx = obj.optInt("index", -1)
                    val text = obj.optString("translatedText", "").trim()
                    if (idx in slice.indices && text.isNotEmpty()) {
                        translatedMap[idx] = text
                    }
                }
            }

            slice.forEachIndexed { idx, rawCue ->
                val translated = translatedMap[idx] ?: rawCue.text
                results.add(
                    DubbedCue(
                        startMs = rawCue.startMs,
                        endMs = rawCue.endMs,
                        originalText = rawCue.text,
                        translatedText = translated,
                        detectedSourceLanguage = detectedLang
                    )
                )
            }
        }
        return results
    }
}
