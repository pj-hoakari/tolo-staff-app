package dev.usbharu.tolo_staff.runtime

/**
 * A deploy target the app can connect to.
 *
 * The tenant URL is the only environment-specific URL that has to be supplied.
 * The gateway, issuer and resource base are derived from its root domain unless
 * an explicit override is given. No tenant ID or event ID belongs here: both
 * are resolved at runtime.
 */
data class DeploymentEnvironment(
    val id: String,
    val displayName: String,
    val tenantUrl: String,
    val gatewayUrlOverride: String? = null,
    val issuerUrlOverride: String? = null,
    val resourceBaseUrlOverride: String? = null,
    val isDebugOnly: Boolean = false,
    val singleOriginStack: Boolean = false,
) {
    fun resolveUrls(): DeploymentUrls {
        val tenant = UrlParts.parse(tenantUrl)
        require(tenant.path.isEmpty() || tenant.path == "/") {
            "tenantUrl must not contain a path: $tenantUrl"
        }
        require(tenant.query.isEmpty() && tenant.fragment.isEmpty()) {
            "tenantUrl must not contain a query or fragment: $tenantUrl"
        }
        if (!isDebugOnly) {
            require(tenant.scheme == "https") {
                "tenantUrl must use https in non-debug environments: $tenantUrl"
            }
        }

        val labels = tenant.host.split('.').filter(String::isNotBlank)
        val minimumLabels = if (singleOriginStack) 2 else 3
        require(labels.size >= minimumLabels) {
            "tenantUrl must contain a tenant subdomain and a root domain: $tenantUrl"
        }

        val tenantSubdomain = labels.first()
        val rootDomain = labels.drop(1).joinToString(".")
        val scheme = tenant.scheme
        val portSuffix = tenant.port?.let { ":$it" } ?: ""
        val origin = tenant.origin()

        val gatewayUrl = gatewayUrlOverride
            ?: if (singleOriginStack) origin else "$scheme://api.$rootDomain$portSuffix"
        val issuerUrl = issuerUrlOverride
            ?: if (singleOriginStack) origin else "$scheme://auth.$rootDomain$portSuffix"
        val resourceBaseUrl = resourceBaseUrlOverride
            ?: if (singleOriginStack) "$scheme://api.$rootDomain$portSuffix" else gatewayUrl

        DeploymentUrls.validate(
            id = id,
            tenantSubdomain = tenantSubdomain,
            gatewayUrl = gatewayUrl,
            issuerUrl = issuerUrl,
            resourceBaseUrl = resourceBaseUrl,
        )
        if (!isDebugOnly) {
            require(UrlParts.parse(gatewayUrl).scheme == "https") {
                "gatewayUrl must use https in non-debug environments: $gatewayUrl"
            }
            require(UrlParts.parse(issuerUrl).scheme == "https") {
                "issuerUrl must use https in non-debug environments: $issuerUrl"
            }
            require(UrlParts.parse(resourceBaseUrl).scheme == "https") {
                "resourceBaseUrl must use https in non-debug environments: $resourceBaseUrl"
            }
        }
        return DeploymentUrls(
            tenantSubdomain = tenantSubdomain,
            gatewayUrl = gatewayUrl,
            issuerUrl = issuerUrl,
            resourceBaseUrl = resourceBaseUrl,
        )
    }
}

data class DeploymentUrls(
    val tenantSubdomain: String,
    val gatewayUrl: String,
    val issuerUrl: String,
    val resourceBaseUrl: String,
) {
    internal companion object {
        fun validate(
            id: String,
            tenantSubdomain: String,
            gatewayUrl: String,
            issuerUrl: String,
            resourceBaseUrl: String,
        ) {
            require(id.isNotBlank()) { "environment id must not be blank" }
            require(tenantSubdomain.isNotBlank()) { "tenant subdomain must not be blank" }
            require(tenantSubdomain.none { it == '.' || it.isWhitespace() }) {
                "tenant subdomain must be a single label: $tenantSubdomain"
            }
            validateHttpUrl("gatewayUrl", gatewayUrl)
            validateHttpUrl("issuerUrl", issuerUrl)
            validateHttpUrl("resourceBaseUrl", resourceBaseUrl)
        }

        private fun validateHttpUrl(name: String, value: String) {
            require(isHttpUrl(value)) { "$name must be an http(s) URL: $value" }
            val parts = UrlParts.parse(value)
            require(parts.path.isEmpty() || parts.path == "/") {
                "$name must not contain a path: $value"
            }
            require(parts.query.isEmpty() && parts.fragment.isEmpty()) {
                "$name must not contain a query or fragment: $value"
            }
        }

        private fun isHttpUrl(value: String): Boolean =
            value.startsWith("http://") || value.startsWith("https://")
    }
}

internal data class UrlParts(
    val scheme: String,
    val host: String,
    val port: Int?,
    val path: String,
    val query: String,
    val fragment: String,
) {
    companion object {
        fun parse(value: String): UrlParts {
            require(value.isNotBlank()) { "URL must not be blank" }
            require(value.none { it.isWhitespace() || it.isISOControl() }) {
                "URL must not contain whitespace or control characters: $value"
            }
            val schemeSeparator = value.indexOf("://")
            require(schemeSeparator > 0) { "URL must start with a scheme: $value" }
            val scheme = value.substring(0, schemeSeparator).lowercase()
            require(scheme == "http" || scheme == "https") {
                "URL scheme must be http or https: $value"
            }

            val rest = value.substring(schemeSeparator + 3)
            val authorityEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
                .let { if (it < 0) rest.length else it }
            val authority = rest.substring(0, authorityEnd)
            require(authority.isNotBlank()) { "URL must contain a host: $value" }
            require('@' !in authority) { "URL must not contain userinfo: $value" }

            val pathAndMore = rest.substring(authorityEnd)
            val fragmentIndex = pathAndMore.indexOf('#')
            val fragment = if (fragmentIndex >= 0) pathAndMore.substring(fragmentIndex + 1) else ""
            val withoutFragment = if (fragmentIndex >= 0) pathAndMore.substring(0, fragmentIndex) else pathAndMore
            val queryIndex = withoutFragment.indexOf('?')
            val query = if (queryIndex >= 0) withoutFragment.substring(queryIndex + 1) else ""
            val path = if (queryIndex >= 0) withoutFragment.substring(0, queryIndex) else withoutFragment

            val host: String
            val port: Int?
            if (authority.startsWith("[")) {
                val closing = authority.indexOf(']')
                require(closing > 0) { "IPv6 host must be closed with ]: $value" }
                require(closing == authority.lastIndex || authority[closing + 1] == ':') {
                    "invalid authority in URL: $value"
                }
                host = authority.substring(1, closing)
                val portPart = authority.substring(closing + 1)
                port = if (portPart.startsWith(":")) {
                    parsePort(portPart.substring(1), value)
                } else {
                    null
                }
            } else {
                require('[' !in authority && ']' !in authority) {
                    "invalid host in URL: $value"
                }
                val colon = authority.indexOf(':')
                if (colon >= 0) {
                    require(authority.indexOf(':', colon + 1) < 0) {
                        "invalid host in URL: $value"
                    }
                    host = authority.substring(0, colon)
                    port = parsePort(authority.substring(colon + 1), value)
                } else {
                    host = authority
                    port = null
                }
            }

            require(host.isNotBlank()) { "URL must contain a host: $value" }
            val normalizedHost = host.lowercase()
            require(isValidHost(normalizedHost)) { "invalid host in URL: $value" }
            return UrlParts(
                scheme = scheme,
                host = normalizedHost,
                port = port,
                path = path,
                query = query,
                fragment = fragment,
            )
        }

        private fun parsePort(rawPort: String, value: String): Int {
            require(rawPort.isNotEmpty() && rawPort.all(Char::isDigit)) {
                "invalid port in URL: $value"
            }
            val port = rawPort.toIntOrNull() ?: error("invalid port in URL: $value")
            require(port in 1..65535) { "port must be between 1 and 65535: $value" }
            return port
        }

        private fun isValidHost(host: String): Boolean {
            if (host.isEmpty() || host.length > 253) return false
            if (':' in host) {
                return host.any { it in '0'..'9' || it in 'a'..'f' } &&
                    host.all { it in '0'..'9' || it in 'a'..'f' || it == ':' || it == '.' } &&
                    host != ":" &&
                    ":::" !in host
            }
            val labels = host.split('.')
            return labels.all { label ->
                label.isNotEmpty() &&
                    label.length <= 63 &&
                    label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' } &&
                    !label.startsWith('-') &&
                    !label.endsWith('-')
            }
        }
    }

    fun origin(): String {
        val hostPart = if (host.contains(':')) "[$host]" else host
        val portPart = port?.let { ":$it" } ?: ""
        return "$scheme://$hostPart$portPart"
    }
}
