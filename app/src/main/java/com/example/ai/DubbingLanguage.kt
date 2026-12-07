package com.example.ai

import java.util.Locale

enum class DubbingLanguage(
    val code: String,
    val nativeLabel: String,
    val englishName: String,
    val ttsLocales: List<Locale>
) {
    BENGALI(
        code = "bn",
        nativeLabel = "বাংলা",
        englishName = "Bengali",
        ttsLocales = listOf(Locale("bn", "BD"), Locale("bn", "IN"), Locale("bn"))
    ),
    HINDI(
        code = "hi",
        nativeLabel = "हिन्दी",
        englishName = "Hindi",
        ttsLocales = listOf(Locale("hi", "IN"), Locale("hi"))
    ),
    ENGLISH(
        code = "en",
        nativeLabel = "English",
        englishName = "English",
        ttsLocales = listOf(Locale.US, Locale.UK, Locale.ENGLISH)
    ),
    URDU(
        code = "ur",
        nativeLabel = "اردو",
        englishName = "Urdu",
        ttsLocales = listOf(Locale("ur", "PK"), Locale("ur", "IN"), Locale("ur"))
    ),
    ARABIC(
        code = "ar",
        nativeLabel = "العربية",
        englishName = "Arabic",
        ttsLocales = listOf(Locale("ar", "SA"), Locale("ar"))
    ),
    TAMIL(
        code = "ta",
        nativeLabel = "தமிழ்",
        englishName = "Tamil",
        ttsLocales = listOf(Locale("ta", "IN"), Locale("ta"))
    ),
    TELUGU(
        code = "te",
        nativeLabel = "తెలుగు",
        englishName = "Telugu",
        ttsLocales = listOf(Locale("te", "IN"), Locale("te"))
    ),
    SPANISH(
        code = "es",
        nativeLabel = "Español",
        englishName = "Spanish",
        ttsLocales = listOf(Locale("es", "ES"), Locale("es", "MX"), Locale("es"))
    ),
    FRENCH(
        code = "fr",
        nativeLabel = "Français",
        englishName = "French",
        ttsLocales = listOf(Locale.FRENCH, Locale.FRANCE)
    ),
    JAPANESE(
        code = "ja",
        nativeLabel = "日本語",
        englishName = "Japanese",
        ttsLocales = listOf(Locale.JAPANESE, Locale.JAPAN)
    );

    companion object {
        fun fromCode(code: String?): DubbingLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: BENGALI
    }
}

enum class DubbingMode(val label: String, val subtitle: String) {
    VOICE_AND_SUBTITLES("AI Voice + Sub", "Speaks translated dialogue & shows subtitles"),
    SUBTITLES_ONLY("Subtitles Only", "Original actors' voice with translated subtitles"),
    ORIGINAL("Original Audio", "Plays original video audio without translation")
}
