package dev.usbharu.tolo_staff.logging

import android.util.Log

internal actual fun platformLog(
    level: LogLevel,
    tag: String,
    message: String,
    throwable: Throwable?,
) {
    val priority = when (level) {
        LogLevel.TRACE -> Log.VERBOSE
        LogLevel.DEBUG -> Log.DEBUG
        LogLevel.INFO -> Log.INFO
        LogLevel.WARN -> Log.WARN
        LogLevel.ERROR -> Log.ERROR
    }
    try {
        Log.println(priority, tag, message)
        if (throwable != null) {
            Log.println(priority, tag, throwable.stackTraceToString())
        }
    } catch (_: Throwable) {
        // android.util.Log is not mocked in Android host JVM tests.
        println("[${level.name}][$tag] $message")
        if (throwable != null) {
            println(throwable.stackTraceToString())
        }
    }
}
