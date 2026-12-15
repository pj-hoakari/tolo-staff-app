package dev.usbharu.tolo_staff.streaming

import kotlin.time.Instant

/**
 * Compares timestamp strings chronologically, not lexicographically.
 *
 * ISO-8601 strings emitted by Instant.toString() omit trailing fractional
 * zeroes, so a plain string comparison misorders values such as `...00Z` and
 * `...00.5Z`. Values that cannot be parsed fall back to string ordering, and
 * usable timestamps sort after missing/invalid ones.
 */
fun compareIsoTimestamps(a: String?, b: String?): Int {
    val normalizedA = a?.trim()?.takeUnless { it.isEmpty() || it.equals("null", ignoreCase = true) }
    val normalizedB = b?.trim()?.takeUnless { it.isEmpty() || it.equals("null", ignoreCase = true) }
    val instantA = normalizedA?.let { value -> runCatching { Instant.parse(value) }.getOrNull() }
    val instantB = normalizedB?.let { value -> runCatching { Instant.parse(value) }.getOrNull() }
    return when {
        instantA != null && instantB != null -> instantA.compareTo(instantB)
        instantA != null -> 1
        instantB != null -> -1
        else -> (normalizedA ?: "").compareTo(normalizedB ?: "")
    }
}
