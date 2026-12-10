package com.proxyapp.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A single log line.  Held in a ring buffer of ~2000 entries and surfaced
 * in the Logs screen.
 */
data class LogEntry(
    val timestamp: Long = System.currentTimeMillis(),
    val level: Level,
    val tag: String,
    val message: String
) {
    enum class Level { DEBUG, INFO, WARN, ERROR }

    private fun formatTime(): String =
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(timestamp))

    fun format(): String = "${formatTime()} ${level.name.first()} $tag: $message"
}
