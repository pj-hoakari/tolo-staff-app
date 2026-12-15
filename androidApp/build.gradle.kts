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
configurations.configureEach {
    // Firebase Firestore pulls grpc-okhttp 1.62.2 while kotlinx-rpc brings
    // grpc-core 1.79.0. Align all io.grpc modules to avoid NoSuchMethodError
    // when Firestore opens its watch stream.
    resolutionStrategy.eachDependency {
        if (requested.group == "io.grpc") {
            useVersion("1.79.0")
        }
    }
}

dependencies {
    implementation(projects.sharedLogic) {
        exclude(group = "io.grpc", module = "grpc-protobuf-lite")
    }

    implementation(libs.androidx.activity.compose)
    implementation(libs.appauth.android)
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
            "TOLO_ENVIRONMENT_ID" to "tolo.environmentId",
            "TOLO_STACK_URL" to "tolo.stack.url",
            "TOLO_STACK_GATEWAY_URL" to "tolo.stack.gatewayUrl",
            "TOLO_STACK_ISSUER_URL" to "tolo.stack.issuerUrl",
            "TOLO_STACK_RESOURCE_BASE_URL" to "tolo.stack.resourceBaseUrl",
            "TOLO_STAGING_TENANT_URL" to "tolo.staging.tenantUrl",
            "TOLO_STAGING_GATEWAY_URL" to "tolo.staging.gatewayUrl",
            "TOLO_STAGING_ISSUER_URL" to "tolo.staging.issuerUrl",
            "TOLO_STAGING_RESOURCE_BASE_URL" to "tolo.staging.resourceBaseUrl",
            "TOLO_FIREBASE_PROJECT_ID" to "tolo.firebase.projectId",
            "TOLO_FIREBASE_APP_ID" to "tolo.firebase.appId",
            "TOLO_FIREBASE_API_KEY" to "tolo.firebase.apiKey",
            "TOLO_FIREBASE_SENDER_ID" to "tolo.firebase.senderId",
            "TOLO_FIREBASE_USE_EMULATOR" to "tolo.firebase.useEmulator",
            "TOLO_FIREBASE_EMULATOR_HOST" to "tolo.firebase.emulatorHost",
            "TOLO_FIREBASE_FIRESTORE_PORT" to "tolo.firebase.firestorePort",
            "TOLO_FIREBASE_AUTH_PORT" to "tolo.firebase.authPort",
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
