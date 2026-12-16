import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.skie)
    alias(libs.plugins.kotlinxRpc)
}

kotlin {
    jvm()

    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "SharedLogic"
            isStatic = true
            binaryOption("bundleId", "dev.usbharu.tolostaff.SharedLogic")
        }
    }
    
    androidLibrary {
       namespace = "dev.usbharu.tolo_staff.sharedLogic"
       compileSdk {
           version = release(libs.versions.android.compileSdk.get().toInt()) {
               minorApiLevel = libs.versions.android.compileSdkMinor.get().toInt()
           }
       }
       minSdk = libs.versions.android.minSdk.get().toInt()
    
       compilerOptions {
           jvmTarget = JvmTarget.JVM_17
       }
       androidResources {
           enable = true
       }
       withHostTest {
           isIncludeAndroidResources = true
       }
    }
    
    sourceSets {
        androidMain.dependencies {
            implementation(project.dependencies.platform(libs.firebase.android.bom.get()))
            implementation(libs.gitlive.firebase.firestore)
            implementation(libs.gitlive.firebase.auth)
            implementation(libs.ktor.client.okhttp)
        }
        commonMain.dependencies {
            implementation(libs.koin.core)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kotlinx.datetime)
            implementation(libs.ktor.client.core)
            // Required by the generated service interfaces and the kotlinx-rpc
            // compiler plugin. RPC calls themselves go through Connect instead.
            api(libs.kotlinx.rpc.grpc.core)
            api(libs.kotlinx.rpc.protobuf)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
            implementation(libs.ktor.client.mock)
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        jvmMain.dependencies {
            implementation(libs.ktor.client.okhttp)
        }
        jvmTest.dependencies {
            implementation(libs.kotlin.testJunit)
        }
    }
}

rpc {
    protoc()
}


configurations.configureEach {
    // kotlinx-rpc-grpc-core is only needed for the generated service
    // descriptors. Its transport shim pulls io.grpc/grpc-okhttp (JVM/Android)
    // and the native gRPC implementation (iOS); Connect replaces that transport.
    exclude(group = "org.jetbrains.kotlinx", module = "kotlinx-rpc-grpc-core-shim")
    if (
        name == "androidCompileClasspath" ||
        name == "androidRuntimeClasspath" ||
        name.endsWith("AndroidCompileClasspath") ||
        name.endsWith("AndroidRuntimeClasspath")
    ) {
        exclude(
            group = "com.google.api.grpc",
            module = "proto-google-common-protos"
        )
    }
}