package dev.usbharu.tolo_staff.runtime

actual fun defaultDeploymentEnvironment(): DeploymentEnvironment = EnvironmentCatalog.local(
    gatewayUrl = "http://127.0.0.1:8080",
    issuerUrl = "http://auth.tolo.localhost:18080",
    resourceBaseUrl = "https://api.example.com",
)
