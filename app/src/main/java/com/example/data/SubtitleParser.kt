package com.example.data

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

data class RawSubtitleCue(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

object SubtitleParser {

    private val TIME_RANGE_REGEX = Regex(
        """(\d{1,2}:)?\d{2}:\d{2}[,.]\d{3}\s*-->\s*(\d{1,2}:)?\d{2}:\d{2}[,.]\d{3}"""
    )

    fun parse(inputStream: InputStream): List<RawSubtitleCue> {
        val lines = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).readLines()
        val cues = mutableListOf<RawSubtitleCue>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim().removePrefix("\uFEFF")
            if (TIME_RANGE_REGEX.containsMatchIn(line)) {
                val parts = line.split("-->")
                if (parts.size >= 2) {
                    val startMs = parseTimestampMs(parts[0].trim())
                    val endPart = parts[1].trim().split(Regex("\\s+")).firstOrNull().orEmpty()
                    val endMs = parseTimestampMs(endPart)
                    i++
                    val textLines = mutableListOf<String>()
                    while (i < lines.size && lines[i].isNotBlank()) {
                        val cleaned = lines[i].replace(Regex("<[^>]*>"), "").trim()
                        if (cleaned.isNotEmpty()) {
                            textLines.add(cleaned)
                        }
                        i++
                    }
                    val fullText = textLines.joinToString(" ").trim()
                    if (fullText.isNotEmpty() && endMs > startMs) {
                        cues.add(RawSubtitleCue(startMs, endMs, fullText))
                    }
                }
            }
            i++
        }
        return cues
    }

    private fun parseTimestampMs(raw: String): Long {
        val normalized = raw.replace(',', '.')
        val mainAndMs = normalized.split('.')
        val hms = mainAndMs[0].split(':').mapNotNull { it.toLongOrNull() }
        val ms = mainAndMs.getOrNull(1)?.padEnd(3, '0')?.take(3)?.toLongOrNull() ?: 0L
        return when (hms.size) {
            3 -> (hms[0] * 3600 + hms[1] * 60 + hms[2]) * 1000 + ms
            2 -> (hms[0] * 60 + hms[1]) * 1000 + ms
            else -> 0L
        }
    }
}
