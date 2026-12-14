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
) {
    fun resolveUrls(): DeploymentUrls {
        val tenant = UrlParts.parse(tenantUrl)
        require(tenant.path.isEmpty() || tenant.path == "/") {
            "tenantUrl must not contain a path: $tenantUrl"
        }

        val labels = tenant.host.split('.').filter(String::isNotBlank)
        require(labels.size >= 2) {
            "tenantUrl must contain a tenant subdomain and a root domain: $tenantUrl"
        }

        val tenantSubdomain = labels.first()
        val rootDomain = labels.drop(1).joinToString(".")
        val scheme = tenant.scheme

        val gatewayUrl = gatewayUrlOverride ?: "$scheme://api.$rootDomain"
        val issuerUrl = issuerUrlOverride ?: "$scheme://auth.$rootDomain"
        val resourceBaseUrl = resourceBaseUrlOverride ?: "$scheme://api.$rootDomain"

        DeploymentUrls.validate(
            id = id,
            tenantSubdomain = tenantSubdomain,
            gatewayUrl = gatewayUrl,
            issuerUrl = issuerUrl,
            resourceBaseUrl = resourceBaseUrl,
        )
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
    val gatewayHost: String
        get() = UrlParts.parse(gatewayUrl).host

    val gatewayPort: Int
        get() = UrlParts.parse(gatewayUrl).port
            ?: if (gatewayUrl.startsWith("https://")) 443 else 80

    val gatewaySecure: Boolean
        get() = gatewayUrl.startsWith("https://")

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
            require(isHttpUrl(gatewayUrl)) { "gatewayUrl must be an http(s) URL: $gatewayUrl" }
            require(isHttpUrl(issuerUrl)) { "issuerUrl must be an http(s) URL: $issuerUrl" }
            require(isHttpUrl(resourceBaseUrl)) {
                "resourceBaseUrl must be an http(s) URL: $resourceBaseUrl"
            }
            UrlParts.parse(gatewayUrl).let { gateway ->
                require(gateway.path.isEmpty() || gateway.path == "/") {
                    "gatewayUrl must not contain a path: $gatewayUrl"
                }
                require(gateway.query.isEmpty() && gateway.fragment.isEmpty()) {
                    "gatewayUrl must not contain a query or fragment: $gatewayUrl"
                }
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
                host = authority.substring(1, closing)
                val portPart = authority.substring(closing + 1)
                port = if (portPart.startsWith(":")) {
                    portPart.substring(1).toIntOrNull()
                        ?: error("invalid port in URL: $value")
                } else {
                    null
                }
            } else {
                val colon = authority.lastIndexOf(':')
                if (colon >= 0 && authority.indexOf(':') == colon) {
                    host = authority.substring(0, colon)
                    port = authority.substring(colon + 1).toIntOrNull()
                        ?: error("invalid port in URL: $value")
                } else {
                    host = authority
                    port = null
                }
            }

            require(host.isNotBlank()) { "URL must contain a host: $value" }
            return UrlParts(
                scheme = scheme,
                host = host.lowercase(),
                port = port,
                path = path,
                query = query,
                fragment = fragment,
            )
        }
    }
}
