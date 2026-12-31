package com.playnest.player.subtitles

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Offline subtitle translation with ML Kit. Google's language model downloads
 * once (Wi-Fi only when [wifiOnly] is set, matching Settings → Downloads),
 * then translation happens on-device. ML Kit is a Google library; this is
 * disclosed in Settings → Privacy.
 */
class SubtitleTranslator(
    sourceLanguage: String = TranslateLanguage.ENGLISH,
    targetLanguage: String = TranslateLanguage.HINDI,
    private val wifiOnly: Boolean = true,
) {
    private val translator: Translator = Translation.getClient(
        TranslatorOptions.Builder()
            .setSourceLanguage(sourceLanguage)
            .setTargetLanguage(targetLanguage)
            .build(),
    )
    private val cache = mutableMapOf<String, String>()
    @Volatile private var ready = false

    suspend fun ensureModel(): Boolean {
        if (ready) return true
        val ok = suspendCancellableCoroutine<Boolean> { continuation ->
            val conditions = DownloadConditions.Builder().apply {
                if (wifiOnly) requireWifi()
            }.build()
            translator.downloadModelIfNeeded(conditions)
                .addOnSuccessListener { if (continuation.isActive) continuation.resume(true) }
                .addOnFailureListener { if (continuation.isActive) continuation.resume(false) }
        }
        ready = ok
        return ok
    }

    suspend fun translate(text: String): String {
        if (text.isBlank()) return text
        cache[text]?.let { return it }
        if (!ensureModel()) return text
        val result = suspendCancellableCoroutine<String> { continuation ->
            translator.translate(text)
                .addOnSuccessListener { if (continuation.isActive) continuation.resume(it) }
                .addOnFailureListener { if (continuation.isActive) continuation.resume(text) }
        }
        cache[text] = result
        return result
    }

    fun close() {
        runCatching { translator.close() }
    }
}
