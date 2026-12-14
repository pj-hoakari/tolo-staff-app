This is a Kotlin Multiplatform project targeting Android, iOS.

* [/iosApp](./iosApp/iosApp) contains an iOS application. Even if you’re sharing your UI with Compose Multiplatform,
  you need this entry point for your iOS app. This is also where you should add SwiftUI code for your project.

* [/sharedLogic](./sharedLogic/src) is for the code that will be shared between app targets in the project.
  The most important subfolder is [commonMain](./sharedLogic/src/commonMain/kotlin). If preferred, you
  can add code to the platform-specific folders here too.

* [/sharedUI](./sharedUI/src) is for code that will be shared across your Compose Multiplatform applications.
  It contains several subfolders:
  - [commonMain](./sharedUI/src/commonMain/kotlin) is for code that’s common for all targets.
  - Other folders are for Kotlin code that will be compiled for only the platform indicated in the folder name.
    For example, if you want to use Apple’s CoreCrypto for the iOS part of your Kotlin app,
    the [iosMain](./sharedUI/src/iosMain/kotlin) folder would be the right place for such calls.
    Similarly, if you want to edit the Desktop (JVM) specific part, the [jvmMain](./sharedUI/src/jvmMain/kotlin)
    folder is the appropriate location.

### Environment configuration

The app derives the tenant subdomain from a tenant URL and resolves the tenant ID with
`ResolveTenantSubdomain`. Events are listed after the tenant is resolved; neither a tenant ID nor an
event ID is configured by hand.

Android reads `local.properties`:

```properties
tolo.environmentId=local
# Required only when environmentId=staging. Do not commit the real value.
tolo.staging.tenantUrl=
# Optional overrides. The defaults are https://api.<root> and https://auth.<root>.
tolo.staging.gatewayUrl=
tolo.staging.issuerUrl=
tolo.staging.resourceBaseUrl=
```

iOS reads the matching `TOLO_*` values. Put local environment values in
`iosApp/Configuration/Config.local.xcconfig`, which is git-ignored. The committed
`iosApp/Configuration/Config.xcconfig` contains empty defaults only.

The app signs in through the IdP with Authorization Code + PKCE. It does not read
access tokens from build configuration. The current tenant is resolved from the
tenant URL, and the event access token is issued when an event is selected.

### Running the apps

Use the run configurations provided by the run widget in your IDE's toolbar. You can also use these commands and options:

- Android app: `./gradlew :androidApp:assembleDebug`
- iOS app: open the [/iosApp](./iosApp) directory in Xcode and run it from there.

### Running tests

Use the run button in your IDE's editor gutter, or run tests using Gradle tasks:

- Android tests: `./gradlew :sharedUI:testAndroidHostTest :sharedLogic:testAndroidHostTest`
- iOS tests: `./gradlew :sharedLogic:iosSimulatorArm64Test`

---

Learn more about [Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html)…