package dev.usbharu.tolo_staff.logging

import kotlin.concurrent.Volatile

class AppLogger private constructor(
    private val tag: String,
) {
    inline fun trace(message: () -> String) {
        if (minLevel <= LogLevel.TRACE) log(LogLevel.TRACE, message())
    }

    inline fun debug(message: () -> String) {
        if (minLevel <= LogLevel.DEBUG) log(LogLevel.DEBUG, message())
    }

    inline fun info(message: () -> String) {
        if (minLevel <= LogLevel.INFO) log(LogLevel.INFO, message())
    }

    inline fun warn(message: () -> String) {
        if (minLevel <= LogLevel.WARN) log(LogLevel.WARN, message())
    }

    inline fun warn(throwable: Throwable, message: () -> String) {
        if (minLevel <= LogLevel.WARN) {
            logWithThrowable(LogLevel.WARN, message(), throwable)
        }
    }

    inline fun error(message: () -> String) {
        if (minLevel <= LogLevel.ERROR) log(LogLevel.ERROR, message())
    }

    inline fun error(throwable: Throwable, message: () -> String) {
        if (minLevel <= LogLevel.ERROR) {
            logWithThrowable(LogLevel.ERROR, message(), throwable)
        }
    }

    fun log(level: LogLevel, message: String) {
        logInternal(level, message, null)
    }

    @PublishedApi
    internal fun logWithThrowable(level: LogLevel, message: String, throwable: Throwable) {
        logInternal(level, message, throwable)
    }

    @PublishedApi
    internal fun logInternal(level: LogLevel, message: String, throwable: Throwable?) {
        if (level < minLevel) return
        val formatted = if (throwable != null) {
            "$message cause=${throwable::class.simpleName}:${throwable.message}"
        } else {
            message
        }
        val stackTrace = if (level >= LogLevel.WARN && minLevel <= LogLevel.DEBUG) {
            throwable ?: Throwable("Stack trace for ${level.name} log")
        } else {
            null
        }
        platformLog(level, tag, formatted, stackTrace)
    }

    companion object {
        @Volatile
        var minLevel: LogLevel = LogLevel.INFO

        fun withTag(tag: String): AppLogger = AppLogger(tag)
    }
}

enum class LogLevel {
    TRACE,
    DEBUG,
    INFO,
    WARN,
    ERROR,
}

internal expect fun platformLog(
    level: LogLevel,
    tag: String,
    message: String,
    throwable: Throwable?,
)
