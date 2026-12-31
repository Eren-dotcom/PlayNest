package com.playnest.player.ai

import android.content.Context
import android.net.Uri
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import java.io.DataInputStream
import java.io.File
import java.io.IOException

data class CaptionGenerationResult(
    val file: File,
    val cueCount: Int,
    val audioDurationMs: Long,
)

/** Offline Whisper transcription of a local video's decoded audio. */
class OfflineCaptioner(private val context: Context) {
    private val windowSamples = 30 * PcmAudioExtractor.TARGET_SAMPLE_RATE
    private val overlapSamples = 5 * PcmAudioExtractor.TARGET_SAMPLE_RATE
    private val strideSamples = windowSamples - overlapSamples

    fun generate(
        sourceUri: Uri,
        model: WhisperModel,
        outputFile: File,
        isCancelled: () -> Boolean = { false },
        onStage: (String) -> Unit = {},
        onProgress: (Float) -> Unit = {},
        language: String = "",
    ): CaptionGenerationResult {
        require(model.encoder.isFile && model.decoder.isFile && model.tokens.isFile) {
            "The imported Whisper model is incomplete"
        }
        val requestedLanguage = CaptionLanguage.normalize(language)
            ?: throw IllegalArgumentException("Enter a supported Whisper language code or leave it blank to detect")
        val englishOnly = CaptionLanguage.normalize(model.language) == "en"
        if (englishOnly && requestedLanguage.isNotEmpty() &&
            !CaptionLanguage.isEnglish(requestedLanguage)
        ) {
            throw IllegalArgumentException("This is an English-only Whisper model; choose en or blank")
        }
        val whisperLanguage = if (englishOnly) {
            "en"
        } else {
            requestedLanguage.ifEmpty { model.language }
        }
        val workDirectory = File(context.filesDir, "ai/work").apply { mkdirs() }
        val pcmFile = File(workDirectory, "captions-${System.nanoTime()}.pcm")
        val temporarySrt = File(outputFile.parentFile, "${outputFile.name}.tmp")
        outputFile.parentFile?.mkdirs()
        var recognizer: OfflineRecognizer? = null
        try {
            onStage("Decoding audio on this device…")
            onProgress(0.05f)
            PcmAudioExtractor.extract(
                context = context,
                sourceUri = sourceUri,
                outputFile = pcmFile,
                isCancelled = isCancelled,
            )
            if (isCancelled()) throw AiTaskCancelledException()
            val audioDurationMs = pcmFile.length() / 32L
            if (audioDurationMs <= 0L) throw IOException("The video audio track is empty")

            val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 2)
            val whisper = OfflineWhisperModelConfig(
                encoder = model.encoder.absolutePath,
                decoder = model.decoder.absolutePath,
                // Empty asks multilingual Whisper models to detect the language.
                language = whisperLanguage,
                enableTokenTimestamps = true,
                enableSegmentTimestamps = false,
            )
            val modelConfig = OfflineModelConfig(
                whisper = whisper,
                numThreads = threads,
                tokens = model.tokens.absolutePath,
                modelType = "whisper",
            )
            val config = OfflineRecognizerConfig(modelConfig = modelConfig)
            val activeRecognizer = OfflineRecognizer(config = config)
            recognizer = activeRecognizer

            onStage("Transcribing audio offline…")
            val cues = mutableListOf<AiCaptionCue>()
            DataInputStream(pcmFile.inputStream().buffered()).use { input ->
                var windowStartSample = 0L
                var overlapTail: FloatArray? = null
                while (true) {
                    if (isCancelled()) throw AiTaskCancelledException()
                    val samples = if (overlapTail == null) {
                        readWindow(input, windowSamples)
                    } else {
                        // Keep five seconds of context from the previous window. The next
                        // 25 seconds are new audio, so no PCM is skipped or re-read from disk.
                        val next = readWindow(input, strideSamples) ?: break
                        val tail = overlapTail
                        FloatArray(tail.size + next.size).also { combined ->
                            tail.copyInto(combined)
                            next.copyInto(combined, tail.size)
                        }
                    } ?: break
                    val windowStartMs = windowStartSample * 1_000L /
                        PcmAudioExtractor.TARGET_SAMPLE_RATE
                    val windowDurationMs = samples.size * 1_000L /
                        PcmAudioExtractor.TARGET_SAMPLE_RATE
                    val stream = activeRecognizer.createStream()
                    try {
                        stream.acceptWaveform(samples, PcmAudioExtractor.TARGET_SAMPLE_RATE)
                        activeRecognizer.decode(stream)
                        val result = activeRecognizer.getResult(stream)
                        cues += CaptionTiming.fromWindow(
                            windowStartMs = windowStartMs,
                            windowDurationMs = windowDurationMs,
                            text = result.text,
                            tokens = result.tokens,
                            timestampsSeconds = result.timestamps,
                            durationsSeconds = result.durations,
                        )
                    } finally {
                        stream.release()
                    }
                    val throughSample = windowStartSample + samples.size
                    onProgress(0.10f + 0.85f * throughSample.toFloat() /
                        (pcmFile.length() / 2f).coerceAtLeast(1f))
                    if (samples.size < windowSamples) break
                    overlapTail = samples.copyOfRange(windowSamples - overlapSamples, windowSamples)
                    windowStartSample += strideSamples
                }
            }
            if (isCancelled()) throw AiTaskCancelledException()
            val boundedCues = CaptionTiming.cleanOverlappingCues(cues)
            if (boundedCues.isEmpty()) {
                throw IOException("No speech captions were recognized; check the model and audio track")
            }
            temporarySrt.writeText(CaptionTiming.toSrt(boundedCues), Charsets.UTF_8)
            replaceFile(temporarySrt, outputFile, isCancelled)
            onProgress(1f)
            onStage("Captions ready")
            return CaptionGenerationResult(outputFile, boundedCues.size, audioDurationMs)
        } catch (error: Throwable) {
            runCatching { temporarySrt.delete() }
            throw error
        } finally {
            runCatching { recognizer?.release() }
            runCatching { pcmFile.delete() }
        }
    }

    private fun readWindow(input: DataInputStream, maximumSamples: Int): FloatArray? {
        val samples = FloatArray(maximumSamples)
        var count = 0
        while (count < maximumSamples) {
            val low = input.read()
            if (low < 0) break
            val high = input.read()
            if (high < 0) throw IOException("Truncated PCM audio")
            val value = (low or (high shl 8)).toShort()
            samples[count++] = value.toFloat() / 32_768f
        }
        return if (count == 0) null else samples.copyOf(count)
    }

    private fun replaceFile(
        source: File,
        destination: File,
        isCancelled: () -> Boolean,
    ) {
        if (source.canonicalFile == destination.canonicalFile) {
            throw IOException("Cannot replace a file with itself")
        }
        if (isCancelled()) throw AiTaskCancelledException()
        if (destination.exists() && !destination.delete()) {
            throw IOException("Cannot replace the previous caption file")
        }
        if (!source.renameTo(destination)) {
            try {
                source.inputStream().use { input ->
                    destination.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (isCancelled()) throw AiTaskCancelledException()
                            val count = input.read(buffer)
                            if (count < 0) break
                            if (count > 0) output.write(buffer, 0, count)
                        }
                    }
                }
            } catch (error: Throwable) {
                runCatching { destination.delete() }
                throw error
            }
            source.delete()
        }
    }
}
