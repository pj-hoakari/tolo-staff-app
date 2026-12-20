package dev.usbharu.tolo_staff

import android.net.Uri
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import net.openid.appauth.connectivity.ConnectionBuilder

internal class LocalDevelopmentConnectionBuilder(
    issuer: URI,
) : ConnectionBuilder {
    internal constructor(issuer: Uri) : this(URI(issuer.toString()))

    init {
        require(issuer.scheme.equals("http", ignoreCase = true)) {
            "Cleartext OIDC requires an http issuer"
        }
        require(isLocalHost(issuer.host)) {
            "Cleartext OIDC issuer must be a loopback/local host: ${issuer.host}"
        }
    }

    override fun openConnection(uri: Uri): HttpURLConnection =
        openConnection(URI(uri.toString()))

    internal fun openConnection(uri: URI): HttpURLConnection {
        return when (uri.scheme?.lowercase()) {
            "https" -> openHttpConnection(uri)
            "http" -> {
                require(isLocalHost(uri.host)) {
                    "Cleartext OIDC endpoint must use a loopback/local host: ${uri.host}"
                }
                openHttpConnection(uri)
            }
            else -> throw IllegalArgumentException(
                "Cleartext OIDC endpoint must use http or https: ${uri.scheme}"
            )
        }
    }

    private fun openHttpConnection(uri: URI): HttpURLConnection =
        (URL(uri.toString()).openConnection() as HttpURLConnection).apply {
            connectTimeout = TIMEOUT_MILLIS
            readTimeout = READ_TIMEOUT_MILLIS
            instanceFollowRedirects = false
        }

    internal companion object {
        const val TIMEOUT_MILLIS = 15_000
        const val READ_TIMEOUT_MILLIS = 10_000

        fun isLocalHost(host: String?): Boolean {
            val normalized = normalizeHost(host) ?: return false
            return normalized == "localhost" ||
                normalized.endsWith(".localhost") ||
                normalized == "127.0.0.1" ||
                normalized == "10.0.2.2" ||
                normalized == "::1"
        }

        private fun normalizeHost(host: String?): String? = host
            ?.trim()
            ?.removePrefix("[")
            ?.removeSuffix("]")
            ?.substringBefore('%')
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() }
    }
}
