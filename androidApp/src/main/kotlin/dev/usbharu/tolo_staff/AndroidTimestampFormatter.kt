package dev.usbharu.tolo_staff

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal object AndroidTimestampFormatter {
    private val formatter = DateTimeFormatter.ofPattern("M/d HH:mm", Locale.JAPAN)

    fun format(rawValue: String?): String? {
        val raw = rawValue?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val instant = parseInstantOrNull(raw) ?: return raw
        return formatter.format(instant.atZone(ZoneId.systemDefault()))
    }

    private fun parseInstantOrNull(raw: String): Instant? =
        runCatching { Instant.parse(raw) }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(raw).toInstant() }.getOrNull()
}
