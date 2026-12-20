package dev.usbharu.tolo_staff

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.time.Instant

internal object AndroidTimestampFormatter {
    fun format(rawValue: String?): String? {
        val raw = rawValue?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val instant = runCatching { Instant.parse(raw) }.getOrNull() ?: return raw
        val formatter = SimpleDateFormat("M/d HH:mm", Locale.JAPAN).apply {
            timeZone = TimeZone.getDefault()
        }
        return formatter.format(Date(instant.toEpochMilliseconds()))
    }
}
