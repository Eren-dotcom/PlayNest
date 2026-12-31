package com.playnest.player.ai

import kotlin.math.max
import kotlin.math.min

data class AiCaptionCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

/** Builds bounded, readable cues from one offline Whisper audio window. */
object CaptionTiming {
    const val MAX_CUE_CHARACTERS = 84
    private const val MAX_TOKEN_CUE_MS = 7_000L
    private const val MIN_CUE_MS = 250L

    /**
     * Token timestamps are start times in seconds and durations are optional token durations.
     * If the model does not expose attention timings, text is distributed over the known audio
     * window instead of inventing word-level alignment.
     */
    fun fromWindow(
        windowStartMs: Long,
        windowDurationMs: Long,
        text: String,
        tokens: Array<String> = emptyArray(),
        timestampsSeconds: FloatArray = FloatArray(0),
        durationsSeconds: FloatArray = FloatArray(0),
    ): List<AiCaptionCue> {
        val start = max(0L, windowStartMs)
        val duration = max(1L, windowDurationMs)
        val end = addExact(start, duration) ?: return emptyList()
        val cleanText = text.replace(Regex("\\s+"), " ").trim()
        if (cleanText.isEmpty()) return emptyList()

        val timed = timedCues(start, end, tokens, timestampsSeconds, durationsSeconds)
        if (timed.isNotEmpty()) return timed
        return fallbackCues(start, end, cleanText)
    }

    /**
     * Cleans cues produced by overlapping audio windows. Identical overlapping text is merged,
     * contained duplicate fragments are discarded, and a later distinct cue is trimmed at the
     * previous cue's end so the resulting SRT never has overlapping cues.
     */
    fun cleanOverlappingCues(cues: List<AiCaptionCue>): List<AiCaptionCue> {
        val sorted = cues.map { cue ->
            cue.copy(text = normalizeCueText(cue.text))
        }.filter { cue ->
            cue.startMs >= 0L && cue.endMs > cue.startMs && cue.text.isNotEmpty()
        }.sortedWith(compareBy<AiCaptionCue> { it.startMs }.thenByDescending { it.endMs })
        val cleaned = mutableListOf<AiCaptionCue>()
        sorted.forEach { cue ->
            val previous = cleaned.lastOrNull()
            if (previous != null && cue.startMs < previous.endMs) {
                val previousText = cueTextKey(previous.text)
                val cueText = cueTextKey(cue.text)
                if (previousText == cueText) {
                    // The same words can be recognized in both overlapping windows. Keep one
                    // cue and extend it only when the second window provides a later end time.
                    cleaned[cleaned.lastIndex] = previous.copy(
                        endMs = maxOf(previous.endMs, cue.endMs),
                    )
                    return@forEach
                }
                if (cue.endMs <= previous.endMs && previousText.contains(cueText)) {
                    return@forEach
                }
                val trimmed = cue.copy(startMs = previous.endMs)
                if (trimmed.endMs > trimmed.startMs) cleaned += trimmed
                return@forEach
            }
            cleaned += cue
        }
        return cleaned
    }

    private fun normalizeCueText(value: String): String =
        value.replace('▁', ' ').replace(Regex("\\s+"), " ").trim()

    private fun cueTextKey(value: String): String = normalizeCueText(value).lowercase()

    fun toSrt(cues: List<AiCaptionCue>): String = buildString {
        cues.forEachIndexed { index, cue ->
            if (index > 0) append('\n')
            append(index + 1).append('\n')
            append(formatTimestamp(cue.startMs)).append(" --> ")
                .append(formatTimestamp(cue.endMs)).append('\n')
            append(cue.text.replace("-->", "–>")).append('\n')
        }
    }

    fun formatTimestamp(timeMs: Long): String {
        val value = max(0L, timeMs)
        val hours = value / 3_600_000L
        val minutes = (value / 60_000L) % 60L
        val seconds = (value / 1_000L) % 60L
        val millis = value % 1_000L
        return "%02d:%02d:%02d,%03d".format(hours, minutes, seconds, millis)
    }

    private fun timedCues(
        windowStartMs: Long,
        windowEndMs: Long,
        tokens: Array<String>,
        timestamps: FloatArray,
        durations: FloatArray,
    ): List<AiCaptionCue> {
        if (tokens.isEmpty() || timestamps.size != tokens.size) return emptyList()
        val usable = tokens.indices.filter { index ->
            tokens[index].isNotBlank() && timestamps[index].isFinite() && timestamps[index] >= 0f &&
                (durations.size != tokens.size || !durations[index].isFinite() || durations[index] >= 0f)
        }
        if (usable.size < 2 || usable.none { timestamps[it] > 0f }) return emptyList()

        val result = mutableListOf<AiCaptionCue>()
        var groupStart = windowStartMs
        var groupEnd = windowStartMs
        var groupText = StringBuilder()
        var haveGroup = false

        fun finishGroup(finalEnd: Long) {
            val value = groupText.toString().trim()
            if (value.isNotEmpty() && haveGroup) {
                val boundedStart = groupStart.coerceIn(windowStartMs, windowEndMs)
                // A cue cannot have positive duration when its start is already at the window end.
                if (boundedStart < windowEndMs) {
                    val boundedEnd = finalEnd.coerceAtLeast(boundedStart + 1L)
                        .coerceAtMost(windowEndMs)
                    if (boundedEnd > boundedStart) {
                        result += AiCaptionCue(boundedStart, boundedEnd, value)
                    }
                }
            }
            groupText = StringBuilder()
            haveGroup = false
        }

        fun tokenStart(index: Int): Long {
            val relativeMs = (timestamps[index] * 1_000f).toLong().coerceAtLeast(0L)
            return addExact(windowStartMs, relativeMs)
                ?.coerceIn(windowStartMs, windowEndMs)
                ?: windowEndMs
        }

        usable.forEachIndexed { position, tokenIndex ->
            val tokenStartMs = tokenStart(tokenIndex)
            val nextStartMs = usable.getOrNull(position + 1)?.let { next -> tokenStart(next) }
                ?: windowEndMs
            val durationMs = if (durations.size == tokens.size && durations[tokenIndex].isFinite()) {
                (durations[tokenIndex] * 1_000f).toLong().coerceAtLeast(0L)
            } else {
                0L
            }
            val durationEndMs = addExact(tokenStartMs, durationMs) ?: windowEndMs
            val tokenEndMs = maxOf(durationEndMs, nextStartMs)
                .coerceAtMost(windowEndMs)

            if (!haveGroup) {
                groupStart = tokenStartMs.coerceIn(windowStartMs, windowEndMs)
                groupEnd = tokenEndMs
                haveGroup = true
            }
            groupText.append(tokens[tokenIndex].replace('▁', ' '))
            groupEnd = maxOf(groupEnd, tokenEndMs)

            val tooLong = groupText.length >= MAX_CUE_CHARACTERS
            val tooSlow = tokenStartMs - groupStart >= MAX_TOKEN_CUE_MS
            val sentenceEnd = tokens[tokenIndex].trim().lastOrNull()?.let { it in ".!?。！？" } == true
            if (tooLong || tooSlow || sentenceEnd) {
                val minimumEnd = addExact(tokenStartMs, MIN_CUE_MS) ?: windowEndMs
                finishGroup(maxOf(groupEnd, minimumEnd))
                if (position < usable.lastIndex) {
                    groupStart = tokenStartMs
                    haveGroup = false
                }
            }
        }
        if (haveGroup) finishGroup(windowEndMs)
        return result.filter { it.endMs > it.startMs && it.text.isNotBlank() }
    }

    private fun fallbackCues(startMs: Long, endMs: Long, text: String): List<AiCaptionCue> {
        val pieces = splitText(text).filter { it.isNotBlank() }
        if (pieces.isEmpty()) return emptyList()
        val totalWeight = pieces.sumOf { it.length.toLong().coerceAtLeast(1L) }.coerceAtLeast(1L)
        val result = mutableListOf<AiCaptionCue>()
        var cursor = startMs
        pieces.forEachIndexed { index, piece ->
            val pieceEnd = if (index == pieces.lastIndex) {
                endMs
            } else {
                val duration = endMs - startMs
                val weight = piece.length.toLong().coerceAtLeast(1L)
                // Double avoids overflowing a Long product for very large synthetic windows;
                // the result is clamped back into the known audio window below.
                val share = (duration.toDouble() * weight.toDouble() / totalWeight.toDouble())
                    .toLong().coerceIn(1L, duration.coerceAtLeast(1L))
                val candidateEnd = addExact(cursor, share) ?: endMs
                min(endMs, candidateEnd)
            }
            if (pieceEnd > cursor) result += AiCaptionCue(cursor, pieceEnd, piece)
            cursor = maxOf(cursor, pieceEnd)
        }
        return result
    }

    private fun addExact(left: Long, right: Long): Long? = try {
        Math.addExact(left, right)
    } catch (_: ArithmeticException) {
        null
    }

    private fun splitText(text: String): List<String> {
        val sentences = text.split(Regex("(?<=[.!?。！？])\\s+")).flatMap { sentence ->
            splitLong(sentence)
        }
        val packed = mutableListOf<String>()
        var current = ""
        sentences.forEach { sentence ->
            val candidate = if (current.isEmpty()) sentence else "$current $sentence"
            if (candidate.length <= MAX_CUE_CHARACTERS) {
                current = candidate
            } else {
                if (current.isNotEmpty()) packed += current
                current = sentence
            }
        }
        if (current.isNotEmpty()) packed += current
        return packed.flatMap { splitLong(it) }
    }

    private fun splitLong(value: String): List<String> {
        if (value.length <= MAX_CUE_CHARACTERS) return listOf(value)
        val result = mutableListOf<String>()
        var remaining = value
        while (remaining.length > MAX_CUE_CHARACTERS) {
            val window = remaining.take(MAX_CUE_CHARACTERS + 1)
            val splitAt = window.lastIndexOf(' ').takeIf { it > MAX_CUE_CHARACTERS / 2 }
                ?: MAX_CUE_CHARACTERS
            result += remaining.take(splitAt).trim()
            remaining = remaining.drop(splitAt).trimStart()
        }
        if (remaining.isNotEmpty()) result += remaining
        return result
    }
}
