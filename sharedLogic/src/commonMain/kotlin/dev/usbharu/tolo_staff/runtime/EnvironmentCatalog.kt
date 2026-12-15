package dev.usbharu.tolo_staff.runtime

object EnvironmentCatalog {
    fun local(
        tenantUrl: String = "http://test.tolo.localhost",
        gatewayUrl: String? = null,
        issuerUrl: String? = null,
        resourceBaseUrl: String? = null,
    ): DeploymentEnvironment = DeploymentEnvironment(
        id = LOCAL_ID,
        displayName = "Local",
        tenantUrl = tenantUrl,
        gatewayUrlOverride = gatewayUrl,
        issuerUrlOverride = issuerUrl,
        resourceBaseUrlOverride = resourceBaseUrl,
        isDebugOnly = true,
        singleOriginStack = true,
    )

    fun staging(
        tenantUrl: String,
        gatewayUrlOverride: String? = null,
        issuerUrlOverride: String? = null,
        resourceBaseUrlOverride: String? = null,
    ): DeploymentEnvironment = remote(
        id = STAGING_ID,
        displayName = "Staging",
        tenantUrl = tenantUrl,
        gatewayUrlOverride = gatewayUrlOverride,
        issuerUrlOverride = issuerUrlOverride,
        resourceBaseUrlOverride = resourceBaseUrlOverride,
    )

    fun prod(
        tenantUrl: String,
        gatewayUrlOverride: String? = null,
        issuerUrlOverride: String? = null,
        resourceBaseUrlOverride: String? = null,
    ): DeploymentEnvironment = remote(
        id = PROD_ID,
        displayName = "Production",
        tenantUrl = tenantUrl,
        gatewayUrlOverride = gatewayUrlOverride,
        issuerUrlOverride = issuerUrlOverride,
        resourceBaseUrlOverride = resourceBaseUrlOverride,
    )

    private fun remote(
        id: String,
        displayName: String,
        tenantUrl: String,
        gatewayUrlOverride: String?,
        issuerUrlOverride: String?,
        resourceBaseUrlOverride: String?,
    ): DeploymentEnvironment = DeploymentEnvironment(
        id = id,
        displayName = displayName,
        tenantUrl = tenantUrl,
        gatewayUrlOverride = gatewayUrlOverride,
        issuerUrlOverride = issuerUrlOverride,
        resourceBaseUrlOverride = resourceBaseUrlOverride,
    )

    const val LOCAL_ID = "local"
    const val STAGING_ID = "staging"
    const val PROD_ID = "prod"
}
