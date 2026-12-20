package dev.usbharu.tolo_staff.logging

import platform.Foundation.NSLog

internal actual fun platformLog(
    level: LogLevel,
    tag: String,
    message: String,
    throwable: Throwable?,
) {
    val text = buildString {
        append("[${level.name}][$tag] $message")
        if (throwable != null) {
            append('\n')
            append(throwable.stackTraceToString())
        }
    }
    NSLog(text.replace("%", "%%"))
}
