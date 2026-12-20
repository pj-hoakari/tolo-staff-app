package dev.usbharu.tolo_staff.logging

internal actual fun platformLog(
    level: LogLevel,
    tag: String,
    message: String,
    throwable: Throwable?,
) {
    println("[${level.name}][$tag] $message")
    if (throwable != null) {
        println(throwable.stackTraceToString())
    }
}
