package dev.usbharu.tolo_staff.runtime

actual fun defaultDeploymentEnvironment(): DeploymentEnvironment = EnvironmentCatalog.local(
    gatewayUrl = "http://10.0.2.2:18090",
    issuerUrl = "http://auth.tolo.localhost",
    resourceBaseUrl = "https://api.example.com",
)
