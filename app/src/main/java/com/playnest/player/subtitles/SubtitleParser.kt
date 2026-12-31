package com.playnest.player.subtitles

/** A single timed caption. Times are milliseconds from the start of the local video. */
data class SubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
) {
    init {
        require(startMs >= 0L) { "Subtitle start cannot be negative" }
        require(endMs >= startMs) { "Subtitle end cannot precede its start" }
    }
}

data class ParsedSubtitle(
    val format: SubtitleFormat,
    val cues: List<SubtitleCue>,
)

enum class SubtitleFormat { SRT, VTT, ASS, SSA }

data class SubtitleStyle(
    val textSizeSp: Float = 22f,
    val textColor: Long = 0xFFFFFFFF,
    val backgroundColor: Long = 0x99000000,
    val shadow: Boolean = true,
    val position: SubtitlePosition = SubtitlePosition.BOTTOM,
)

enum class SubtitlePosition { TOP, MIDDLE, BOTTOM }

/** Parses common local subtitle files without using a network service. */
object SubtitleParser {
    private const val MAX_INPUT_CHARS = 8_000_000

    fun parseAuto(text: String): ParsedSubtitle {
        require(text.length <= MAX_INPUT_CHARS) { "Subtitle file is too large" }
        val normalized = stripByteOrderMark(text).replace("\r\n", "\n").replace('\r', '\n')
        return when {
            normalized.lineSequence().firstOrNull()?.trim()?.startsWith("WEBVTT", true) == true ->
                parse(normalized, SubtitleFormat.VTT)
            (normalized.contains("[Events]", ignoreCase = true) ||
                normalized.lineSequence().any { it.trim().startsWith("Dialogue:", true) }) -> {
                val format = if (normalized.contains("[V4+ Styles]", ignoreCase = true)) {
                    SubtitleFormat.ASS
                } else {
                    SubtitleFormat.SSA
                }
                parse(normalized, format)
            }
            else -> parse(normalized, SubtitleFormat.SRT)
        }
    }

    fun parse(text: String, format: SubtitleFormat): ParsedSubtitle {
        require(text.length <= MAX_INPUT_CHARS) { "Subtitle file is too large" }
        val normalized = stripByteOrderMark(text).replace("\r\n", "\n").replace('\r', '\n')
        val cues = when (format) {
            SubtitleFormat.SRT, SubtitleFormat.VTT -> parseCueBlocks(normalized)
            SubtitleFormat.ASS, SubtitleFormat.SSA -> parseAss(normalized)
        }
        return ParsedSubtitle(format, cues.sortedBy { it.startMs })
    }

    /** Adds a subtitle offset without allowing Long overflow to wrap a seek target. */
    fun shiftTime(timeMs: Long, offsetMs: Long): Long? = try {
        Math.addExact(timeMs, offsetMs)
    } catch (_: ArithmeticException) {
        null
    }

    private fun shiftedPosition(positionMs: Long, offsetMs: Long): Long? = try {
        Math.subtractExact(positionMs, offsetMs)
    } catch (_: ArithmeticException) {
        null
    }

    /** Returns all cues visible at [positionMs], including the selected timing offset. */
    fun activeCues(subtitle: ParsedSubtitle, positionMs: Long, offsetMs: Long = 0L): List<SubtitleCue> {
        val shiftedPosition = shiftedPosition(positionMs, offsetMs) ?: return emptyList()
        return subtitle.cues.filter { cue ->
            shiftedPosition >= cue.startMs && shiftedPosition < cue.endMs
        }
    }

    /** Previous/next cue navigation uses the same offset as the visible overlay. */
    fun adjacentCue(
        subtitle: ParsedSubtitle,
        positionMs: Long,
        offsetMs: Long,
        direction: Int,
    ): SubtitleCue? {
        require(direction == -1 || direction == 1)
        val shiftedPosition = shiftedPosition(positionMs, offsetMs) ?: return null
        return if (direction > 0) {
            subtitle.cues.firstOrNull { it.startMs > shiftedPosition }
        } else {
            subtitle.cues.lastOrNull { it.endMs <= shiftedPosition }
        }
    }

    /** Supports SRT/VTT timestamps and ASS centisecond timestamps. */
    fun parseTimestamp(value: String): Long? {
        val clean = value.trim().replace(',', '.')
        val dateParts = clean.split(':')
        if (dateParts.size !in 2..3) return null
        val secondsParts = dateParts.last().split('.')
        if (secondsParts.size > 2 || secondsParts[0].isEmpty()) return null
        val secondText = secondsParts[0]
        val minuteText = dateParts[dateParts.size - 2]
        val hourText = if (dateParts.size == 3) dateParts[0] else "0"
        if (secondText.any { it !in '0'..'9' } ||
            minuteText.any { it !in '0'..'9' } ||
            hourText.any { it !in '0'..'9' }
        ) {
            return null
        }
        val seconds = secondText.toLongOrNull() ?: return null
        val minutes = minuteText.toLongOrNull() ?: return null
        val hours = hourText.toLongOrNull() ?: return null
        val fraction = secondsParts.getOrElse(1) { "" }
        if (fraction.any { !it.isDigit() }) return null
        val fractionMs = when {
            fraction.isEmpty() -> 0L
            fraction.length == 1 -> fraction.toLongOrNull()?.times(100) ?: return null
            fraction.length == 2 -> fraction.toLongOrNull()?.times(10) ?: return null
            else -> fraction.take(3).padEnd(3, '0').toLongOrNull() ?: return null
        }
        if (minutes !in 0..59 || seconds !in 0..59 || hours < 0) return null
        return try {
            val totalMinutes = Math.addExact(Math.multiplyExact(hours, 60L), minutes)
            val totalSeconds = Math.addExact(Math.multiplyExact(totalMinutes, 60L), seconds)
            Math.addExact(Math.multiplyExact(totalSeconds, 1_000L), fractionMs)
        } catch (_: ArithmeticException) {
            null
        }
    }

    fun toSrt(cues: List<SubtitleCue>): String = buildString {
        cues.forEachIndexed { index, cue ->
            append(index + 1).append('\n')
            append(formatTimestamp(cue.startMs)).append(" --> ").append(formatTimestamp(cue.endMs)).append('\n')
            append(cue.text).append("\n\n")
        }
    }

    fun toVtt(cues: List<SubtitleCue>): String = buildString {
        append("WEBVTT\n\n")
        cues.forEach { cue ->
            // VTT requires a dot before milliseconds; SRT uses a comma.
            append(formatTimestamp(cue.startMs).replace(',', '.')).append(" --> ")
                .append(formatTimestamp(cue.endMs).replace(',', '.')).append('\n')
            append(cue.text).append("\n\n")
        }
    }

    fun formatTimestamp(timeMs: Long): String {
        val safe = timeMs.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val minutes = (safe / 60_000L) % 60L
        val seconds = (safe / 1000L) % 60L
        val millis = safe % 1000L
        return "%02d:%02d:%02d,%03d".format(hours, minutes, seconds, millis)
    }

    private fun parseCueBlocks(text: String): List<SubtitleCue> {
        // A blank line separates cues in normal SRT/VTT files. Also accept a time line immediately
        // following a caption, which is common in hand-written files.
        val lines = text.lines()
        val cues = mutableListOf<SubtitleCue>()
        var index = 0
        while (index < lines.size) {
            val timeIndex = findTimeLine(lines, index)
            if (timeIndex < 0) break
            val parts = lines[timeIndex].split("-->", limit = 2)
            if (parts.size != 2) {
                index = timeIndex + 1
                continue
            }
            val start = parseTimestamp(parts[0])
            if (start == null) {
                index = timeIndex + 1
                continue
            }
            val end = parseTimestamp(parts[1].trim().split(' ', '\t').first())
            if (end == null) {
                index = timeIndex + 1
                continue
            }
            val captionLines = mutableListOf<String>()
            var cursor = timeIndex + 1
            while (cursor < lines.size && lines[cursor].isNotBlank() &&
                !lines[cursor].contains("-->")
            ) {
                // In hand-written SRT, a numeric cue identifier can immediately follow the prior
                // caption without a blank line. Do not absorb that identifier into the caption.
                if (captionLines.isNotEmpty() && cursor + 1 < lines.size &&
                    lines[cursor + 1].contains("-->") && lines[cursor].trim().toIntOrNull() != null
                ) break
                captionLines += lines[cursor]
                cursor++
            }
            val caption = cleanCaption(captionLines.joinToString("\n"))
            if (caption.isNotEmpty() && end > start) cues += SubtitleCue(start, end, caption)
            index = if (cursor > timeIndex) cursor else timeIndex + 1
        }
        return cues
    }

    private fun findTimeLine(lines: List<String>, fromIndex: Int): Int {
        for (index in fromIndex until lines.size) {
            if (lines[index].contains("-->")) return index
        }
        return -1
    }

    private fun parseAss(text: String): List<SubtitleCue> {
        val cues = mutableListOf<SubtitleCue>()
        var inEvents = false
        var fields = listOf("Layer", "Start", "End", "Style", "Name", "MarginL", "MarginR", "MarginV", "Effect", "Text")
        text.lines().forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.equals("[Events]", ignoreCase = true) -> inEvents = true
                line.startsWith("[") -> inEvents = false
                inEvents && line.startsWith("Format:", ignoreCase = true) ->
                    fields = line.substringAfter(':').split(',').map { it.trim() }
                inEvents && line.startsWith("Dialogue:", ignoreCase = true) -> {
                    val values = line.substringAfter(':').split(',', limit = fields.size)
                    if (values.size < fields.size) return@forEach
                    val startIndex = fields.indexOfFirst { it.equals("Start", true) }
                    val endIndex = fields.indexOfFirst { it.equals("End", true) }
                    val textIndex = fields.indexOfFirst { it.equals("Text", true) }
                    if (startIndex < 0 || endIndex < 0 || textIndex < 0) return@forEach
                    val start = parseTimestamp(values[startIndex]) ?: return@forEach
                    val end = parseTimestamp(values[endIndex]) ?: return@forEach
                    val caption = cleanCaption(
                        values[textIndex]
                            .replace(Regex("\\{[^}]*\\}"), "")
                            .replace("\\N", "\n")
                            .replace("\\n", "\n")
                            .replace("\\h", " "),
                    )
                    if (caption.isNotEmpty() && end > start) cues += SubtitleCue(start, end, caption)
                }
            }
        }
        return cues
    }

    private fun cleanCaption(value: String): String = value
        .replace(Regex("<[^>]*>"), "")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace(Regex("\\{\\$?[^}]*\\}"), "")
        .trim()

    private fun stripByteOrderMark(value: String): String =
        if (value.startsWith("\uFEFF")) value.substring(1) else value
}
