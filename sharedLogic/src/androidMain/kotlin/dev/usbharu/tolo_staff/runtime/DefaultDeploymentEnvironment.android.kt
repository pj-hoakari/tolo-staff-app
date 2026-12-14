package dev.usbharu.tolo_staff.runtime

actual fun defaultDeploymentEnvironment(): DeploymentEnvironment = EnvironmentCatalog.local(
    gatewayUrl = "http://10.0.2.2:8080",
    issuerUrl = "http://auth.tolo.localhost:18080",
    resourceBaseUrl = "https://api.example.com",
)
