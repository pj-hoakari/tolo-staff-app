package dev.usbharu.tolo_staff.runtime

object EnvironmentCatalog {
    fun local(
        tenantUrl: String = "http://test.tolo.localhost",
        gatewayUrl: String,
        issuerUrl: String,
        resourceBaseUrl: String,
    ): DeploymentEnvironment = DeploymentEnvironment(
        id = LOCAL_ID,
        displayName = "Local",
        tenantUrl = tenantUrl,
        gatewayUrlOverride = gatewayUrl,
        issuerUrlOverride = issuerUrl,
        resourceBaseUrlOverride = resourceBaseUrl,
        isDebugOnly = true,
    )

    fun staging(
        tenantUrl: String,
        gatewayUrlOverride: String? = null,
        issuerUrlOverride: String? = null,
        resourceBaseUrlOverride: String? = null,
    ): DeploymentEnvironment = DeploymentEnvironment(
        id = STAGING_ID,
        displayName = "Staging",
        tenantUrl = tenantUrl,
        gatewayUrlOverride = gatewayUrlOverride,
        issuerUrlOverride = issuerUrlOverride,
        resourceBaseUrlOverride = resourceBaseUrlOverride,
    )

    const val LOCAL_ID = "local"
    const val STAGING_ID = "staging"
}
