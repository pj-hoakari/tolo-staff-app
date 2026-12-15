package dev.usbharu.tolo_staff.runtime

actual fun defaultDeploymentEnvironment(): DeploymentEnvironment = EnvironmentCatalog.local(
    gatewayUrl = "http://127.0.0.1:18090",
    issuerUrl = "http://auth.tolo.localhost",
    resourceBaseUrl = "https://api.example.com",
)
