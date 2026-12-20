package dev.usbharu.tolo_staff.feature.appshell

import dev.usbharu.tolo_staff.streaming.ConnectRpcException

internal const val NETWORK_ERROR_MESSAGE = "通信に失敗しました。通信環境を確認して再度お試しください"
internal const val TIMEOUT_ERROR_MESSAGE = "通信がタイムアウトしました。再度お試しください"
internal const val VALIDATION_ERROR_MESSAGE = "入力内容を確認してください"
internal const val SERVER_ERROR_MESSAGE = "サーバーでエラーが発生しました。しばらくしてから再度お試しください"

internal fun Throwable.toUserFacingMessage(fallback: String): String {
    if (this is ConnectRpcException) {
        return code.trim().lowercase().toConnectErrorMessage(
            rawMessage = message?.trim().orEmpty(),
            fallback = fallback,
        )
    }

    val rawMessage = message?.trim().orEmpty()
    if (this is IllegalArgumentException) {
        return rawMessage.takeIf(String::containsJapanese) ?: VALIDATION_ERROR_MESSAGE
    }

    val normalizedMessage = rawMessage.lowercase()
    if (
        normalizedMessage.contains("timeout") ||
        normalizedMessage.contains("timed out") ||
        normalizedMessage.contains("deadline")
    ) {
        return TIMEOUT_ERROR_MESSAGE
    }
    if (
        normalizedMessage.contains("network") ||
        normalizedMessage.contains("unavailable") ||
        normalizedMessage.contains("connection") ||
        normalizedMessage.contains("offline") ||
        normalizedMessage.contains("socket") ||
        normalizedMessage.contains("dns")
    ) {
        return NETWORK_ERROR_MESSAGE
    }

    val normalizedClassName = this::class.simpleName.orEmpty().lowercase()
    if (normalizedClassName.contains("timeout")) {
        return TIMEOUT_ERROR_MESSAGE
    }
    if (
        normalizedClassName.contains("ioexception") ||
        normalizedClassName.contains("unknownhost") ||
        (normalizedClassName.contains("connect") && normalizedClassName.contains("exception"))
    ) {
        return NETWORK_ERROR_MESSAGE
    }

    if (this is IllegalStateException && rawMessage.containsJapanese()) {
        return rawMessage
    }
    return fallback
}

private fun String.toConnectErrorMessage(
    rawMessage: String,
    fallback: String,
): String = when (this) {
    "unauthenticated" -> "認証に失敗しました。再度ログインしてください"
    "permission_denied" -> "この操作を行う権限がありません"
    "not_found" -> "対象のデータが見つかりませんでした"
    "already_exists" -> "すでに登録されています"
    "invalid_argument",
    "out_of_range",
    -> rawMessage.takeIf(String::containsJapanese) ?: VALIDATION_ERROR_MESSAGE
    "failed_precondition" -> rawMessage.takeIf(String::containsJapanese) ?: "現在の状態ではこの操作を実行できません"
    "resource_exhausted" -> "リクエストが集中しています。しばらくしてから再度お試しください"
    "unavailable" -> NETWORK_ERROR_MESSAGE
    "deadline_exceeded" -> TIMEOUT_ERROR_MESSAGE
    "unimplemented" -> "この機能は現在利用できません"
    "internal",
    "unknown",
    "data_loss",
    -> SERVER_ERROR_MESSAGE
    "" -> fallback
    else -> SERVER_ERROR_MESSAGE
}

private fun String.containsJapanese(): Boolean = any { character ->
    character in '\u3040'..'\u30FF' ||
        character in '\u4E00'..'\u9FFF' ||
        character in '\uFF66'..'\uFF9F' ||
        character == '\u3005'
}
