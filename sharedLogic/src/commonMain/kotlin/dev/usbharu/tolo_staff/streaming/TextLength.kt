package dev.usbharu.tolo_staff.streaming

const val MAX_STAFF_MESSAGE_CODE_POINTS = 2000

/** Counts Unicode code points, matching the Operation API's length rule. */
fun String.unicodeCodePointCount(): Int {
    var count = 0
    var index = 0
    while (index < length) {
        val current = this[index]
        if (current.isHighSurrogateChar() && index + 1 < length && this[index + 1].isLowSurrogateChar()) {
            index += 2
        } else {
            index += 1
        }
        count += 1
    }
    return count
}

internal fun normalizeStaffMessageBody(text: String): String {
    val body = text.trim()
    require(body.isNotEmpty()) { "メッセージを入力してください" }
    require(body.unicodeCodePointCount() <= MAX_STAFF_MESSAGE_CODE_POINTS) {
        "メッセージは${MAX_STAFF_MESSAGE_CODE_POINTS}文字以内で入力してください"
    }
    return body
}

private fun Char.isHighSurrogateChar(): Boolean = this in '\uD800'..'\uDBFF'

private fun Char.isLowSurrogateChar(): Boolean = this in '\uDC00'..'\uDFFF'
