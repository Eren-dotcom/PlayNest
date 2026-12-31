package com.playnest.player.ai

/** Validates the exact language codes accepted by the pinned Sherpa Whisper runtime. */
object CaptionLanguage {
    // Keep this set in sync with Sherpa 2.0.4 GetWhisperLanguageTokenId():
    // https://github.com/k2-fsa/sherpa-onnx/blob/v2.0.4/sherpa-onnx/csrc/offline-whisper-model-config.cc
    // Region tags such as en-US are not Whisper language tokens and are rejected.
    private val supportedCodes = setOf(
        "af", "am", "ar", "as", "az", "ba", "be", "bg", "bn", "bo", "br", "bs",
        "ca", "cs", "cy", "da", "de", "el", "en", "es", "et", "eu", "fa", "fi",
        "fo", "fr", "gl", "gu", "ha", "haw", "he", "hi", "hr", "ht", "hu", "hy",
        "id", "is", "it", "ja", "jw", "ka", "kk", "km", "kn", "ko", "la", "lb",
        "ln", "lo", "lt", "lv", "mg", "mi", "mk", "ml", "mn", "mr", "ms", "mt",
        "my", "ne", "nl", "nn", "no", "oc", "pa", "pl", "ps", "pt", "ro", "ru",
        "sa", "sd", "si", "sk", "sl", "sn", "so", "sq", "sr", "su", "sv", "sw",
        "ta", "te", "tg", "th", "tk", "tl", "tr", "tt", "uk", "ur", "uz", "vi",
        "yi", "yo", "zh",
    )

    /** Returns an empty string for automatic detection, or null for an unsupported code. */
    fun normalize(value: String): String? {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || trimmed.equals("auto", ignoreCase = true)) return ""
        val normalized = trimmed.lowercase()
        return normalized.takeIf { it in supportedCodes }
    }

    fun isEnglish(value: String): Boolean = normalize(value) == "en"
}
