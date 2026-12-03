package com.deeper.download.platform

import android.content.Context
import com.deeper.download.core.DiagnosticsBuffer
import com.deeper.download.core.toStoredLine
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The device-side diagnostics log: a [DiagnosticsBuffer] persisted to a
 * private file in the app's internal storage. It records download
 * failures, engine start errors and crashes. It is never sent anywhere —
 * the user reads it on the Diagnostics screen and chooses to copy or
 * share it. See docs/PRIVACY.md.
 */
class Diagnostics(context: Context) {
    private val file = File(context.filesDir, "diagnostics.log")
    private val buffer: DiagnosticsBuffer = load()

    private fun load(): DiagnosticsBuffer = try {
        if (file.isFile) DiagnosticsBuffer.restore(file.readLines()) else DiagnosticsBuffer()
    } catch (e: Exception) {
        DiagnosticsBuffer()
    }

    /** Records one event. Safe to call from any thread; never throws. */
    @Synchronized
    fun log(tag: String, message: String) {
        try {
            buffer.add(System.currentTimeMillis(), tag, message)
            persist()
        } catch (e: Exception) {
            // Diagnostics must never take the app down with it.
        }
    }

    /** The whole log as display text (oldest first), or "" when empty. */
    @Synchronized
    fun text(): String = buffer.format { at -> TIME_FORMAT.format(Date(at)) }

    @Synchronized
    fun isEmpty(): Boolean = buffer.size == 0

    @Synchronized
    fun clear() {
        try {
            buffer.clear()
            file.delete()
        } catch (e: Exception) {
            // Same rule as log(): never throw.
        }
    }

    private fun persist() {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(buffer.entries().joinToString("\n") { it.toStoredLine() })
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    /**
     * Installs the crash recorder: on an uncaught exception the stack
     * trace is written to the log first, then the previous handler runs
     * (so the system crash flow is unchanged).
     */
    fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous is CrashRecordingHandler) return
        Thread.setDefaultUncaughtExceptionHandler(CrashRecordingHandler(this, previous))
    }

    private class CrashRecordingHandler(
        private val diagnostics: Diagnostics,
        private val previous: Thread.UncaughtExceptionHandler?,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, error: Throwable) {
            try {
                val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
                diagnostics.log("crash", "${error.javaClass.simpleName}: ${error.message ?: ""}\n$trace")
            } catch (e: Exception) {
                // Nothing may stop the default handler from running.
            } finally {
                previous?.uncaughtException(thread, error)
            }
        }
    }

    private companion object {
        val TIME_FORMAT = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
    }
}
