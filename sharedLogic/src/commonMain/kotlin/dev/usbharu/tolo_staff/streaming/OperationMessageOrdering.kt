package dev.usbharu.tolo_staff.streaming

fun List<OperationMessage>.sortedOperationMessages(): List<OperationMessage> {
    if (none { it.updatedAt.isNotBlank() && !it.updatedAt.equals("null", ignoreCase = true) }) {
        return toList()
    }

    return sortedWith { a, b ->
        val timestampOrder = compareIsoTimestamps(a.updatedAt, b.updatedAt)
        if (timestampOrder != 0) timestampOrder else a.messageId.compareTo(b.messageId)
    }
}
