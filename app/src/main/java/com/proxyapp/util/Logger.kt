package com.proxyapp.util

import com.proxyapp.data.LogEntry
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.util.concurrent.ConcurrentLinkedDeque

/**
 * Bounded in-memory log buffer + broadcast flow.
 *
 * Used by:
 *   - proxy engine, to emit connection/error logs
 *   - ProxyViewModel, to expose logs to the UI
 */
object Logger {

    private const val MAX_ENTRIES = 2000
    private val buffer = ConcurrentLinkedDeque<LogEntry>()

    private val _flow = MutableSharedFlow<LogEntry>(
        replay = 0,
        extraBufferCapacity = 256
    )
    val flow: SharedFlow<LogEntry> = _flow.asSharedFlow()

    fun snapshot(): List<LogEntry> = buffer.toList()

    fun clear() = buffer.clear()

    fun d(tag: String, msg: String) = emit(LogEntry.Level.DEBUG, tag, msg)
    fun i(tag: String, msg: String) = emit(LogEntry.Level.INFO, tag, msg)
    fun w(tag: String, msg: String) = emit(LogEntry.Level.WARN, tag, msg)
    fun e(tag: String, msg: String, t: Throwable? = null) {
        emit(LogEntry.Level.ERROR, tag, if (t != null) "$msg: ${t.javaClass.simpleName}: ${t.message}" else msg)
    }

    private fun emit(level: LogEntry.Level, tag: String, msg: String) {
        val entry = LogEntry(level = level, tag = tag, message = msg)
        buffer.addFirst(entry)
        while (buffer.size > MAX_ENTRIES) buffer.removeLast()
        _flow.tryEmit(entry)
        when (level) {
            LogEntry.Level.DEBUG -> android.util.Log.d(tag, msg)
            LogEntry.Level.INFO  -> android.util.Log.i(tag, msg)
            LogEntry.Level.WARN  -> android.util.Log.w(tag, msg)
            LogEntry.Level.ERROR -> android.util.Log.e(tag, msg)
        }
    }
}
