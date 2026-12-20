# Keep reflection and serialization metadata.
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature, Exceptions
-keepattributes SourceFile, LineNumberTable

# Ktor
-keep class io.ktor.** { *; }
-keep interface io.ktor.** { *; }
-dontwarn io.ktor.**
-dontwarn org.slf4j.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.**
-dontwarn okio.**

# kotlinx.serialization
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class dev.usbharu.tolo_staff.**$$serializer { *; }
-keepclassmembers class dev.usbharu.tolo_staff.** {
    *** Companion;
}
-keepclasseswithmembers class dev.usbharu.tolo_staff.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# kotlinx-rpc, protobuf, and gRPC generated descriptors/services
-keep class kotlinx.rpc.** { *; }
-keep interface kotlinx.rpc.** { *; }
-keep class io.grpc.** { *; }
-keep interface io.grpc.** { *; }
-keep class com.google.protobuf.** { *; }
-keep class tolo.** { *; }
-keep class authz.** { *; }
-dontwarn kotlinx.rpc.**
-dontwarn io.grpc.**
-dontwarn com.google.protobuf.**
-dontwarn io.perfmark.**
-dontwarn javax.annotation.**
-dontwarn javax.naming.**
-dontwarn org.apache.**

# Firebase and GitLive Firebase wrappers
-keep class com.google.firebase.** { *; }
-keep class dev.gitlive.firebase.** { *; }
-dontwarn com.google.firebase.**
-dontwarn com.google.android.gms.**

# AppAuth
-keep class net.openid.appauth.** { *; }
-dontwarn net.openid.appauth.**

# Koin
-keep class org.koin.** { *; }
-keep interface org.koin.** { *; }
-dontwarn org.koin.**

# Compose
-dontwarn androidx.compose.**
