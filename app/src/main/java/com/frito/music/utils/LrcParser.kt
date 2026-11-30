package com.frito.music.utils

import com.frito.music.data.models.LyricLine

object LrcParser {

    private val TIME_TAG_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?\]""")
    private val SYLLABLE_TAG_REGEX = Regex("""<(\d{1,3}:\d{2}(?:\.\d{1,3})?|\d+)>""")
    private val KARAOKE_TAG_REGEX = Regex("""\{[^}]*\}""")
    private val OFFSET_TAG_REGEX = Regex("""^\[offset:\s*([+-]?\d+)\s*\]$""", RegexOption.IGNORE_CASE)
    private val METADATA_TAG_REGEX = Regex("""^\[(ti|ar|al|by|offset|re|ve|length):.*\]$""", RegexOption.IGNORE_CASE)

    /**
     * Parsea una cadena de texto en formato LRC estándar o extendido a una lista ordenada de LyricLine.
     * Soporta etiquetas [offset:±ms], minutos de 1 a 3 dígitos, limpieza de karaoke y entidades HTML.
     */
    fun parse(lrcContent: String): List<LyricLine> {
        if (lrcContent.isBlank()) return emptyList()

        val lines = lrcContent.lines()
        var globalOffsetMs = 0L

        for (line in lines) {
            val trimmed = line.trim()
            val offsetMatch = OFFSET_TAG_REGEX.matchEntire(trimmed)
            if (offsetMatch != null) {
                globalOffsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                break
            }
        }

        val result = mutableListOf<LyricLine>()

        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            if (METADATA_TAG_REGEX.matches(trimmed)) continue

            val allMatches = TIME_TAG_REGEX.findAll(trimmed).toList()
            if (allMatches.isEmpty()) continue

            val text = trimmed
                .replace(TIME_TAG_REGEX, "")
                .replace(SYLLABLE_TAG_REGEX, "")
                .replace(KARAOKE_TAG_REGEX, "")
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .trim()

            if (text.isEmpty()) continue

            for (match in allMatches) {
                val minutes = match.groupValues[1].toLongOrNull() ?: continue
                val seconds = match.groupValues[2].toLongOrNull() ?: continue
                val fractionStr = match.groupValues.getOrNull(3).orEmpty()

                val millis = when (fractionStr.length) {
                    1 -> (fractionStr.toLongOrNull() ?: 0L) * 100L
                    2 -> (fractionStr.toLongOrNull() ?: 0L) * 10L
                    3 -> fractionStr.toLongOrNull() ?: 0L
                    else -> 0L
                }

                // Según especificación LRC, un offset positivo adelanta la letra (resta tiempo al timestamp)
                val rawTimestampMs = minutes * 60_000L + seconds * 1_000L + millis
                val timestampMs = (rawTimestampMs - globalOffsetMs).coerceAtLeast(0L)
                result.add(LyricLine(timestampMs = timestampMs, text = text))
            }
        }

        return result.sortedBy { it.timestampMs }
    }
}
