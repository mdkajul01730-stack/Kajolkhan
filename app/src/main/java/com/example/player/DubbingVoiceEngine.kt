package com.example.player

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.ai.DubbingLanguage
import com.example.ai.DubbedCue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

private const val TAG = "DubbingVoiceEngine"

enum class TtsStatus {
    INITIALIZING,
    READY,
    VOICE_MISSING,
    UNAVAILABLE
}

class DubbingVoiceEngine(private val context: Context) {

    private var tts: TextToSpeech? = null
    private var isInitialized = false
    private var currentLanguage = DubbingLanguage.BENGALI

    private val _status = MutableStateFlow(TtsStatus.INITIALIZING)
    val status: StateFlow<TtsStatus> = _status.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    init {
        tts = TextToSpeech(context.applicationContext) { initResult ->
            if (initResult == TextToSpeech.SUCCESS) {
                isInitialized = true
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        _isSpeaking.value = false
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _isSpeaking.value = false
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        _isSpeaking.value = false
                    }
                })
                applyLanguage(currentLanguage)
            } else {
                Log.e(TAG, "TextToSpeech initialization failed with code $initResult")
                _status.value = TtsStatus.UNAVAILABLE
            }
        }
    }

    fun setLanguage(language: DubbingLanguage) {
        currentLanguage = language
        if (isInitialized) {
            applyLanguage(language)
        }
    }

    private fun applyLanguage(language: DubbingLanguage) {
        val engine = tts ?: return
        var matchedLocale: Locale? = null
        for (candidate in language.ttsLocales) {
            val availability = engine.isLanguageAvailable(candidate)
            if (availability >= TextToSpeech.LANG_AVAILABLE) {
                matchedLocale = candidate
                break
            }
        }

        if (matchedLocale != null) {
            val res = engine.setLanguage(matchedLocale)
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                _status.value = TtsStatus.VOICE_MISSING
            } else {
                _status.value = TtsStatus.READY
            }
        } else {
            // Try first locale anyway so if TTS downloads data on the fly it works,
            // while reporting VOICE_MISSING to offer the install prompt.
            engine.setLanguage(language.ttsLocales.first())
            _status.value = TtsStatus.VOICE_MISSING
        }
    }

    fun speakCue(cue: DubbedCue, baseSpeechRate: Float) {
        val engine = tts ?: return
        if (!isInitialized || _status.value == TtsStatus.UNAVAILABLE) return

        val durationSec = ((cue.endMs - cue.startMs).coerceAtLeast(1000L)) / 1000f
        val estimatedWords = cue.translatedText.split(Regex("\\s+")).size.coerceAtLeast(1)
        val neededWps = estimatedWords / durationSec
        val adaptiveBoost = if (neededWps > 2.8f) 1.22f else 1.0f
        val rate = (baseSpeechRate * adaptiveBoost).coerceIn(0.75f, 1.55f)

        engine.setSpeechRate(rate)
        engine.setPitch(1.0f)

        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        val utteranceId = "cue_${cue.startMs}"
        engine.speak(cue.translatedText, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
    }

    fun stop() {
        _isSpeaking.value = false
        try {
            tts?.stop()
        } catch (_: Exception) {
        }
    }

    fun createInstallVoiceIntent(): Intent {
        return Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun release() {
        stop()
        try {
            tts?.shutdown()
        } catch (_: Exception) {
        }
        tts = null
        isInitialized = false
    }
}
