package com.playnest.player.ai

enum class WhisperModelPrecision(val label: String) {
    INT8("INT8"),
    FP32("FP32"),
}

/** A pinned official Sherpa Whisper archive that can be downloaded inside PlayNest. */
data class WhisperModelOption(
    val id: String,
    val modelName: String,
    /** Null means language detection; English-only models declare `en`. */
    val defaultLanguage: String?,
    val archiveSizeBytes: Long,
    val sha256: String,
    /** Opt-in only after verifying FP32 entries and their extracted size. Medium is not offered. */
    val supportsFp32: Boolean = false,
) {
    val archiveName: String get() = "sherpa-onnx-whisper-$id.tar.bz2"
    val url: String get() = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/$archiveName"
    val languageLabel: String get() = if (defaultLanguage == "en") "English only" else "Multilingual"
}

object WhisperModelCatalog {
    // Sizes and hashes come from the official asr-models release and its checksum.txt.
    val options: List<WhisperModelOption> = listOf(
        WhisperModelOption(
            id = "tiny.en",
            modelName = "Tiny",
            defaultLanguage = "en",
            archiveSizeBytes = 118_071_777L,
            sha256 = "2bd6cf965c8bb3e068ef9fa2191387ee63a9dfa2a4e37582a8109641c20005dd",
            supportsFp32 = true,
        ),
        WhisperModelOption(
            id = "tiny",
            modelName = "Tiny",
            defaultLanguage = null,
            archiveSizeBytes = 116_204_861L,
            sha256 = "c46116994e539aa165266d96b325252728429c12535eb9d8b6a2b10f129e66b1",
            supportsFp32 = true,
        ),
        WhisperModelOption(
            id = "base.en",
            modelName = "Base",
            defaultLanguage = "en",
            archiveSizeBytes = 208_576_005L,
            sha256 = "475bc7052ce299c007f6d5d5407ba8601f819a2867f6eecee510ed17df581542",
            supportsFp32 = true,
        ),
        WhisperModelOption(
            id = "base",
            modelName = "Base",
            defaultLanguage = null,
            archiveSizeBytes = 207_557_382L,
            sha256 = "911b2083efd7c0dca2ac3b358b75222660dc09fb716d64fbfc417ba6c99ff3de",
            supportsFp32 = true,
        ),
        WhisperModelOption(
            id = "small.en",
            modelName = "Small",
            defaultLanguage = "en",
            archiveSizeBytes = 635_693_775L,
            sha256 = "0cdba2b8aaab69e04847f3427cc9709574112e67913a1a84b7fec3a8729faa9a",
            supportsFp32 = true,
        ),
        WhisperModelOption(
            id = "small",
            modelName = "Small",
            defaultLanguage = null,
            archiveSizeBytes = 639_387_718L,
            sha256 = "486a46afbb7ba798507190ffe02fea2dd726049af212e774537efac6afb210a6",
            supportsFp32 = true,
        ),
        WhisperModelOption(
            id = "medium.en",
            modelName = "Medium",
            defaultLanguage = "en",
            archiveSizeBytes = 1_905_872_689L,
            sha256 = "73d95c169a410b5f23a79f8901374b26e0a16a09ea7f02b5e1db983f4cdfdd67",
            supportsFp32 = false,
        ),
        WhisperModelOption(
            id = "medium",
            modelName = "Medium",
            defaultLanguage = null,
            archiveSizeBytes = 1_931_372_882L,
            sha256 = "614b1172557049069d846c29d9399640bce83a4dd6c580decebd9ce2a4f32c33",
            supportsFp32 = false,
        ),
    )

    fun find(id: String): WhisperModelOption? = options.firstOrNull { it.id == id }
}

internal enum class WhisperFileKind { ENCODER, DECODER, TOKENS }

/** Selects the requested precision's inference files; other variants and test audio are ignored. */
internal fun whisperFileKind(
    entryName: String,
    option: WhisperModelOption,
    precision: WhisperModelPrecision = WhisperModelPrecision.INT8,
): WhisperFileKind? {
    val path = entryName.removePrefix("./")
    if (path.startsWith('/') || path.contains('\\') || path.split('/').any { it == ".." }) {
        return null
    }
    if (precision == WhisperModelPrecision.FP32 && !option.supportsFp32) return null
    val encoderName = when (precision) {
        WhisperModelPrecision.INT8 -> "${option.id}-encoder.int8.onnx"
        WhisperModelPrecision.FP32 -> "${option.id}-encoder.onnx"
    }
    val decoderName = when (precision) {
        WhisperModelPrecision.INT8 -> "${option.id}-decoder.int8.onnx"
        WhisperModelPrecision.FP32 -> "${option.id}-decoder.onnx"
    }
    return when (path.substringAfterLast('/')) {
        encoderName -> WhisperFileKind.ENCODER
        decoderName -> WhisperFileKind.DECODER
        "${option.id}-tokens.txt" -> WhisperFileKind.TOKENS
        else -> null
    }
}

internal fun whisperOutputName(
    kind: WhisperFileKind,
    precision: WhisperModelPrecision,
): String = when (kind) {
    WhisperFileKind.ENCODER -> if (precision == WhisperModelPrecision.FP32) {
        "encoder.onnx"
    } else {
        "encoder.int8.onnx"
    }
    WhisperFileKind.DECODER -> if (precision == WhisperModelPrecision.FP32) {
        "decoder.onnx"
    } else {
        "decoder.int8.onnx"
    }
    WhisperFileKind.TOKENS -> "tokens.txt"
}
