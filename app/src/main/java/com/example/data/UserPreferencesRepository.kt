package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ai.DubbingLanguage
import com.example.ai.DubbingMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "bhashaplay_prefs")

data class UserDubPreferences(
    val targetLanguage: DubbingLanguage = DubbingLanguage.BENGALI,
    val dubbingMode: DubbingMode = DubbingMode.VOICE_AND_SUBTITLES,
    val originalAudioMix: Float = 0.15f,
    val dubVoiceSpeed: Float = 1.05f,
    val subtitleFontScale: Float = 1.0f,
    val autoTranslateNextSegments: Boolean = true,
    val showOriginalSubtitle: Boolean = true
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val TARGET_LANG = stringPreferencesKey("target_language")
        val DUB_MODE = stringPreferencesKey("dub_mode")
        val ORIGINAL_MIX = floatPreferencesKey("original_audio_mix")
        val VOICE_SPEED = floatPreferencesKey("dub_voice_speed")
        val SUB_SCALE = floatPreferencesKey("subtitle_font_scale")
        val AUTO_NEXT = booleanPreferencesKey("auto_translate_next")
        val SHOW_ORIGINAL = booleanPreferencesKey("show_original_subtitle")
    }

    val preferences: Flow<UserDubPreferences> = context.dataStore.data.map { prefs ->
        val lang = DubbingLanguage.fromCode(prefs[Keys.TARGET_LANG])
        val mode = prefs[Keys.DUB_MODE]?.let { name ->
            DubbingMode.entries.firstOrNull { it.name == name }
        } ?: DubbingMode.VOICE_AND_SUBTITLES
        UserDubPreferences(
            targetLanguage = lang,
            dubbingMode = mode,
            originalAudioMix = (prefs[Keys.ORIGINAL_MIX] ?: 0.15f).coerceIn(0f, 1f),
            dubVoiceSpeed = (prefs[Keys.VOICE_SPEED] ?: 1.05f).coerceIn(0.75f, 1.5f),
            subtitleFontScale = (prefs[Keys.SUB_SCALE] ?: 1.0f).coerceIn(0.8f, 1.5f),
            autoTranslateNextSegments = prefs[Keys.AUTO_NEXT] ?: true,
            showOriginalSubtitle = prefs[Keys.SHOW_ORIGINAL] ?: true
        )
    }

    suspend fun setTargetLanguage(language: DubbingLanguage) {
        context.dataStore.edit { it[Keys.TARGET_LANG] = language.code }
    }

    suspend fun setDubbingMode(mode: DubbingMode) {
        context.dataStore.edit { it[Keys.DUB_MODE] = mode.name }
    }

    suspend fun setOriginalAudioMix(mix: Float) {
        context.dataStore.edit { it[Keys.ORIGINAL_MIX] = mix.coerceIn(0f, 1f) }
    }

    suspend fun setDubVoiceSpeed(speed: Float) {
        context.dataStore.edit { it[Keys.VOICE_SPEED] = speed.coerceIn(0.75f, 1.5f) }
    }

    suspend fun setSubtitleFontScale(scale: Float) {
        context.dataStore.edit { it[Keys.SUB_SCALE] = scale.coerceIn(0.8f, 1.5f) }
    }

    suspend fun setAutoTranslateNextSegments(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_NEXT] = enabled }
    }

    suspend fun setShowOriginalSubtitle(show: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_ORIGINAL] = show }
    }
}
