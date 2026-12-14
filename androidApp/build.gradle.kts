import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}
dependencies {
    implementation(projects.sharedLogic) {
        exclude(group = "io.grpc", module = "grpc-protobuf-lite")
    }

    implementation(libs.androidx.activity.compose)
    implementation(libs.appauth.android)
    implementation(libs.grpc.okhttp)
    implementation(libs.koin.core)

    implementation(libs.compose.material3)
    implementation(libs.compose.uiToolingPreview)
    implementation(libs.androidx.navigation.compose)
    implementation(compose.materialIconsExtended)
    debugImplementation(libs.compose.uiTooling)
    debugImplementation(libs.compose.uiTestManifest)
    implementation(libs.grpc.protobuf.lite)

    androidTestImplementation(libs.androidx.testExt.junit)
    androidTestImplementation(libs.compose.uiTestJunit4)
}

android {
    namespace = "dev.usbharu.tolo_staff"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "dev.usbharu.tolo_staff"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["appAuthRedirectScheme"] = "dev.usbharu.tolostaff"

        val localProperties = Properties().apply {
            rootProject.file("local.properties").takeIf { it.exists() }?.reader()?.use(::load)
        }
        fun localValue(key: String, default: String = ""): String =
            localProperties.getProperty(key)?.takeIf { it.isNotBlank() } ?: default

        listOf(
            "TOLO_EVENT_ID" to "tolo.eventId",
            "TOLO_TENANT_ID" to "tolo.tenantId",
            "TOLO_TENANT_ACCESS_TOKEN" to "tolo.tenantAccessToken",
            "TOLO_ACCESS_TOKEN" to "tolo.accessToken",
            "TOLO_ENVIRONMENT_ID" to "tolo.environmentId",
            "TOLO_STAGING_TENANT_URL" to "tolo.staging.tenantUrl",
            "TOLO_STAGING_GATEWAY_URL" to "tolo.staging.gatewayUrl",
            "TOLO_STAGING_ISSUER_URL" to "tolo.staging.issuerUrl",
            "TOLO_STAGING_RESOURCE_BASE_URL" to "tolo.staging.resourceBaseUrl",
        ).forEach { (field, key) ->
            val value = localValue(key, if (field == "TOLO_ENVIRONMENT_ID") "local" else "")
            buildConfigField("String", field, "\"$value\"")
        }
    }
    buildFeatures {
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

configurations.configureEach {
    if (
        name == "debugRuntimeClasspath" ||
        name == "releaseRuntimeClasspath" ||
        name == "debugCompileClasspath" ||
        name == "releaseCompileClasspath"
    ) {
        exclude(
            group = "com.google.api.grpc",
            module = "proto-google-common-protos"
        )
        exclude(
            group = "com.google.protobuf",
            module = "protobuf-java"
        )
    }
}
