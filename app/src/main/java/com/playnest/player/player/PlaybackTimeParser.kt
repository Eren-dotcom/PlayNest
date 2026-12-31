package com.playnest.player.player

/** Parses the time formats used by the jump-to-time control without Android dependencies. */
object PlaybackTimeParser {
    private val digits = Regex("\\d+")
    private val seconds = Regex("(\\d+)(?:\\.(\\d{1,3}))?")

    fun parseToMs(value: String): Long? {
        val input = value.trim()
        if (input.isEmpty() || input.length > 32) return null
        val parts = input.split(':')
        if (parts.size !in 1..3 || parts.any { it.isEmpty() }) return null
        val secondMatch = seconds.matchEntire(parts.last()) ?: return null
        val wholeSeconds = secondMatch.groupValues[1].toLongOrNull() ?: return null
        val fractionMs = secondMatch.groupValues.getOrNull(2)
            ?.takeIf { it.isNotEmpty() }
            ?.padEnd(3, '0')
            ?.toLongOrNull()
            ?: 0L
        if (parts.size > 1 && wholeSeconds > 59L) return null

        val hours: Long
        val minutes: Long
        when (parts.size) {
            1 -> {
                hours = 0L
                minutes = 0L
            }
            2 -> {
                hours = 0L
                minutes = parts[0].takeIf { digits.matches(it) }?.toLongOrNull() ?: return null
            }
            else -> {
                hours = parts[0].takeIf { digits.matches(it) }?.toLongOrNull() ?: return null
                minutes = parts[1].takeIf { digits.matches(it) }?.toLongOrNull() ?: return null
                if (minutes > 59L) return null
            }
        }
        return try {
            val totalSeconds = Math.addExact(
                Math.multiplyExact(hours, 3_600L),
                Math.addExact(Math.multiplyExact(minutes, 60L), wholeSeconds),
            )
            Math.addExact(Math.multiplyExact(totalSeconds, 1_000L), fractionMs)
        } catch (_: ArithmeticException) {
            null
        }
    }
}
