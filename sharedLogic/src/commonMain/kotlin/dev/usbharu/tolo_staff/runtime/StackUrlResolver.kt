package dev.usbharu.tolo_staff.runtime

import dev.usbharu.tolo_staff.logging.AppLogger

/**
 * Resolves the URL entered by the user into the URLs used by the tenant,
 * gateway, issuer and resource identifiers.
 *
 * Local stacks are single-origin: the tenant, gateway and issuer share the
 * entered origin. Staging stacks use a tenant subdomain and derive
 * `api.<root>` and `auth.<root>` from it. Explicit overrides of the configured
 * environment still take precedence when the entered URL matches it.
 */
class StackUrlResolver {
    private val logger = AppLogger.withTag("StackUrlResolver")

    fun resolve(
        inputUrl: String,
        environment: DeploymentEnvironment,
    ): DeploymentUrls {
        val tenantUrl = inputUrl.trim()
        val parsed = UrlParts.parse(tenantUrl)
        require(parsed.path.isEmpty() || parsed.path == "/") {
            "接続先URLにパスは指定できません: $tenantUrl"
        }
        require(parsed.query.isEmpty() && parsed.fragment.isEmpty()) {
            "接続先URLにクエリやフラグメントは指定できません: $tenantUrl"
        }
        if (!environment.isDebugOnly) {
            require(parsed.scheme == "https") {
                "接続先URLはhttpsスキームである必要があります: $tenantUrl"
            }
        }
        val origin = parsed.origin()
        val labels = parsed.host.split('.').filter(String::isNotBlank)
        require(labels.isNotEmpty()) {
            "接続先URLからテナントのサブドメインを取得できません: $tenantUrl"
        }

        val matchedConfiguredTarget = matchesConfiguredTarget(parsed, environment)
        val urls = when {
            environment.singleOriginStack -> resolveSingleOrigin(
                environment = environment,
                tenantSubdomain = labels.first(),
                origin = origin,
                useConfiguredOverrides = matchedConfiguredTarget,
            )

            matchedConfiguredTarget -> environment.resolveUrls()
            else -> resolveSubdomain(environment, labels, parsed, origin, tenantUrl)
        }
        if (!environment.isDebugOnly) {
            requireHttps(urls)
        }
        logger.info {
            "Resolved stack URL: input=$tenantUrl, tenant=${urls.tenantSubdomain}, gateway=${urls.gatewayUrl}, issuer=${urls.issuerUrl}, resource=${urls.resourceBaseUrl}"
        }
        return urls
    }

    private fun resolveSingleOrigin(
        environment: DeploymentEnvironment,
        tenantSubdomain: String,
        origin: String,
        useConfiguredOverrides: Boolean,
    ): DeploymentUrls {
        require(tenantSubdomain.isNotBlank()) {
            "接続先URLからテナントのサブドメインを取得できません"
        }
        return validated(
            environment = environment,
            tenantSubdomain = tenantSubdomain,
            gatewayUrl = if (useConfiguredOverrides) {
                environment.gatewayUrlOverride ?: origin
            } else {
                origin
            },
            issuerUrl = if (useConfiguredOverrides) {
                environment.issuerUrlOverride ?: origin
            } else {
                origin
            },
            resourceBaseUrl = environment.resourceBaseUrlOverride ?: DEFAULT_RESOURCE_BASE_URL,
        )
    }

    private fun resolveSubdomain(
        environment: DeploymentEnvironment,
        labels: List<String>,
        parsed: UrlParts,
        origin: String,
        tenantUrl: String,
    ): DeploymentUrls {
        require(labels.size >= 3) {
            "接続先URLにテナントのサブドメインがありません: $tenantUrl"
        }
        val tenantSubdomain = labels.first()
        val rootDomain = labels.drop(1).joinToString(".")
        val portSuffix = parsed.port?.let { ":$it" } ?: ""
        val gatewayUrl = "${parsed.scheme}://api.$rootDomain$portSuffix"
        val issuerUrl = "${parsed.scheme}://auth.$rootDomain$portSuffix"
        return validated(
            environment = environment,
            tenantSubdomain = tenantSubdomain,
            gatewayUrl = gatewayUrl,
            issuerUrl = issuerUrl,
            resourceBaseUrl = gatewayUrl,
        ).also {
            logger.debug { "Subdomain stack resolved from $origin for root $rootDomain" }
        }
    }

    private fun matchesConfiguredTarget(
        parsed: UrlParts,
        environment: DeploymentEnvironment,
    ): Boolean {
        if (environment.tenantUrl.isBlank()) return false
        if (environment.gatewayUrlOverride == null &&
            environment.issuerUrlOverride == null &&
            environment.resourceBaseUrlOverride == null
        ) {
            return false
        }
        val configured = runCatching { UrlParts.parse(environment.tenantUrl) }.getOrNull()
            ?: return false
        return configured.scheme == parsed.scheme &&
            configured.host == parsed.host &&
            configured.port == parsed.port
    }

    private fun validated(
        environment: DeploymentEnvironment,
        tenantSubdomain: String,
        gatewayUrl: String,
        issuerUrl: String,
        resourceBaseUrl: String,
    ): DeploymentUrls {
        DeploymentUrls.validate(
            id = environment.id,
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

    private fun requireHttps(urls: DeploymentUrls) {
        listOf(urls.gatewayUrl, urls.issuerUrl, urls.resourceBaseUrl).forEach { url ->
            require(UrlParts.parse(url).scheme == "https") {
                "https スキームのURLが必要です: $url"
            }
        }
    }

    private companion object {
        const val DEFAULT_RESOURCE_BASE_URL = "https://api.example.com"
    }
}
