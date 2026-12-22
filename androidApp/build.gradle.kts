import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

fun javaStringLiteral(value: String): String = buildString {
    append('"')
    value.forEach { ch ->
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            else -> if (ch.code < 0x20 || ch.code > 0x7e) {
                append("\\u")
                append(ch.code.toString(16).padStart(4, '0'))
            } else {
                append(ch)
            }
        }
    }
    append('"')
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}
configurations.configureEach {
    // Firebase Firestore pulls an older grpc-okhttp while kotlinx-rpc and the
    // explicit grpc protobuf dependency use the catalog version. Align all
    // io.grpc modules to avoid NoSuchMethodError when Firestore opens its
    // watch stream.
    resolutionStrategy.eachDependency {
        if (requested.group == "io.grpc") {
            useVersion(libs.versions.grpc.get())
        }
    }
}

dependencies {
    implementation(projects.sharedLogic) {
        exclude(group = "io.grpc", module = "grpc-protobuf-lite")
    }

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.viewmodelCompose)
    implementation(libs.androidx.lifecycle.runtimeCompose)
    implementation(libs.appauth.android)
    implementation(libs.koin.core)

    implementation(libs.compose.material3)
    implementation(libs.compose.uiToolingPreview)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.gitlive.firebase.auth)
    implementation(project.dependencies.platform(libs.firebase.android.bom.get()))
    implementation(libs.firebase.messaging)
    implementation(libs.kotlinx.coroutines.playServices)
    implementation(compose.materialIconsExtended)
    debugImplementation(libs.compose.uiTooling)
    debugImplementation(libs.compose.uiTestManifest)
    implementation(libs.grpc.protobuf.lite)

    androidTestImplementation(libs.androidx.testExt.junit)
    androidTestImplementation(libs.compose.uiTestJunit4)

    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
}

val releaseVersionName = providers.environmentVariable("TOLO_RELEASE_VERSION")
    .map { it.trim() }
    .filter { it.isNotEmpty() }
    .orElse("1.0")
    .get()
val releaseVersionCode = providers.environmentVariable("TOLO_VERSION_CODE")
    .orElse("")
    .get()
    .trim()
    .let { raw ->
        if (raw.isEmpty()) {
            1
        } else {
            raw.toIntOrNull()?.takeIf { it > 0 }
                ?: throw GradleException("TOLO_VERSION_CODE must be a positive integer, but was '$raw'")
        }
    }
val releaseSigningEnv = listOf(
    "ANDROID_KEYSTORE_PATH",
    "ANDROID_KEYSTORE_PASSWORD",
    "ANDROID_KEY_ALIAS",
    "ANDROID_KEY_PASSWORD",
).associateWith { name ->
    providers.environmentVariable(name).orNull?.trim()?.takeIf { it.isNotEmpty() }
}
val missingReleaseSigningEnv = releaseSigningEnv.filterValues { it == null }.keys
if (missingReleaseSigningEnv.isNotEmpty() && missingReleaseSigningEnv.size < releaseSigningEnv.size) {
    throw GradleException(
        "Release signing is partially configured; missing environment variable(s): " +
            missingReleaseSigningEnv.joinToString(", ")
    )
}
val hasReleaseSigning = missingReleaseSigningEnv.isEmpty()
val releaseKeystorePath = releaseSigningEnv.getValue("ANDROID_KEYSTORE_PATH")
val releaseKeystorePassword = releaseSigningEnv.getValue("ANDROID_KEYSTORE_PASSWORD")
val releaseKeyAlias = releaseSigningEnv.getValue("ANDROID_KEY_ALIAS")
val releaseKeyPassword = releaseSigningEnv.getValue("ANDROID_KEY_PASSWORD")

val localPropertiesProvider = providers.fileContents(
    rootProject.layout.projectDirectory.file("local.properties")
).asText
    .orElse("")
    .map { text ->
        Properties().apply {
            if (text.isNotEmpty()) {
                text.reader().use(::load)
            }
        }
    }

android {
    namespace = "dev.usbharu.tolo_staff"
    compileSdk {
        version = release(libs.versions.android.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "dev.usbharu.tolo_staff"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = releaseVersionCode
        versionName = releaseVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["appAuthRedirectScheme"] = "dev.usbharu.tolostaff"
        manifestPlaceholders["usesCleartextTraffic"] = "false"

        val localProperties = localPropertiesProvider.get()
        fun configValue(field: String, key: String, default: String = ""): String {
            val environmentValue = providers.environmentVariable(field).orNull?.trim()
            if (!environmentValue.isNullOrEmpty()) {
                return environmentValue
            }
            return localProperties.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() } ?: default
        }

        listOf(
            "TOLO_ENVIRONMENT_ID" to "tolo.environmentId",
            "TOLO_STACK_URL" to "tolo.stack.url",
            "TOLO_STACK_GATEWAY_URL" to "tolo.stack.gatewayUrl",
            "TOLO_STACK_ISSUER_URL" to "tolo.stack.issuerUrl",
            "TOLO_STACK_RESOURCE_BASE_URL" to "tolo.stack.resourceBaseUrl",
            "TOLO_FIREBASE_PROJECT_ID" to "tolo.firebase.projectId",
            "TOLO_FIREBASE_APP_ID" to "tolo.firebase.appId",
            "TOLO_FIREBASE_API_KEY" to "tolo.firebase.apiKey",
            "TOLO_FIREBASE_SENDER_ID" to "tolo.firebase.senderId",
            "TOLO_FIREBASE_USE_EMULATOR" to "tolo.firebase.useEmulator",
            "TOLO_FIREBASE_EMULATOR_HOST" to "tolo.firebase.emulatorHost",
            "TOLO_FIREBASE_FIRESTORE_PORT" to "tolo.firebase.firestorePort",
            "TOLO_FIREBASE_AUTH_PORT" to "tolo.firebase.authPort",
        ).forEach { (field, key) ->
            val value = configValue(field, key, if (field == "TOLO_ENVIRONMENT_ID") "local" else "")
            buildConfigField("String", field, javaStringLiteral(value))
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
    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseKeystorePath!!)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }
    buildTypes {
        getByName("debug") {
            manifestPlaceholders["usesCleartextTraffic"] = "true"
        }
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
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
