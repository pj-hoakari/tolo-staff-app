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

Both `local` and `staging` can connect to any stack URL. The URL difference is
only the stack layout:

- `local` stacks are single-origin. The entered URL is used as the tenant URL,
  the Service Gateway URL and the IdP issuer URL (for example a Quick Tunnel
  URL or another HTTPS origin).
- `staging` stacks use a tenant subdomain and derive `api.<root>` and
  `auth.<root>` from it.

The stack URL can be set at startup or entered on the connection URL screen in
the app. The app resolves the tenant subdomain from the URL with
`ResolveTenantSubdomain` and then lists events; neither a tenant ID nor an event
ID is configured by hand. When a different stack URL is selected, the previous
session is discarded.

Android reads `local.properties`:

```properties
tolo.environmentId=local
# Optional. When blank, local uses the default local compose stack and staging
# opens the connection URL screen.
tolo.stack.url=
# Optional overrides. For local, gateway and issuer default to the entered
# origin. For staging, they default to https://api.<root> and
# https://auth.<root>.
tolo.stack.gatewayUrl=
tolo.stack.issuerUrl=
tolo.stack.resourceBaseUrl=
```

The legacy `tolo.staging.tenantUrl`, `tolo.staging.gatewayUrl`,
`tolo.staging.issuerUrl` and `tolo.staging.resourceBaseUrl` keys are still read
when the matching `tolo.stack.*` key is blank.

`tolo.environmentId=local` (the default) with no stack URL connects to the local
`tolo` compose stack:

| | iOS simulator | Android emulator |
| --- | --- | --- |
| IdP issuer | `http://auth.tolo.localhost` | `http://auth.tolo.localhost` |
| Service Gateway | `http://127.0.0.1:18090` | `http://10.0.2.2:18090` |
| Tenant subdomain | `test` | `test` |
| Firestore emulator | `127.0.0.1:8081` / `9099` | `10.0.2.2:8081` / `9099` |

The gateway on port 18090 and the IdP on port 80 come from `compose.idp.yml`
and `compose.idp-web.yml` in the `tolo` repository. The local seed user is
`user-123` / `password`. The iOS simulator reaches both hosts directly; the
Android emulator does not resolve `*.localhost`, so map `auth.tolo.localhost`
and `tolo.localhost` to `10.0.2.2` (for example in a writable-system AVD's
hosts file) before signing in.

A local single-origin stack (such as the HTTPS Quick Tunnel URL started by
`task local:up` in the `tolo` repository) can be set with `tolo.stack.url` /
`TOLO_STACK_URL` or entered at runtime on the connection URL screen. The local
IdP expects `https://api.example.com` as the resource base unless
`tolo.stack.resourceBaseUrl` / `TOLO_STACK_RESOURCE_BASE_URL` overrides it.

To point at staging, set `tolo.environmentId=staging` and the `tolo.stack.*`
values. iOS reads the matching `TOLO_*` values from
`iosApp/Configuration/Config.local.xcconfig`, which is git-ignored. The legacy
`TOLO_STAGING_*` values remain supported as fallbacks. The committed
`iosApp/Configuration/Config.xcconfig` contains empty stack and Firebase values
only.

The current staging deployment at `https://test.tolo.mercuryksm.net` uses
`https://api.tolo.mercuryksm.net` as the gateway and
`https://auth.tolo.mercuryksm.net` as the issuer. Its IdP expects the resource
host `https://api.example.com`, so set the resource override too:

```properties
# Android local.properties
tolo.environmentId=staging
tolo.stack.url=https\://test.tolo.mercuryksm.net
tolo.stack.gatewayUrl=https\://api.tolo.mercuryksm.net
tolo.stack.issuerUrl=https\://auth.tolo.mercuryksm.net
tolo.stack.resourceBaseUrl=https\://api.example.com
```

```properties
# iOS Config.local.xcconfig
TOLO_ENVIRONMENT_ID=staging
TOLO_STACK_URL=https:/$()/test.tolo.mercuryksm.net
TOLO_STACK_GATEWAY_URL=https:/$()/api.tolo.mercuryksm.net
TOLO_STACK_ISSUER_URL=https:/$()/auth.tolo.mercuryksm.net
TOLO_STACK_RESOURCE_BASE_URL=https:/$()/api.example.com
```

In xcconfig files `//` starts a comment, so the empty `$()` is needed to keep
`https://` intact.

Staging uses the real Firebase project `tolo-staging-9acec`. Set the Firebase
values alongside the staging URLs:

```properties
# Android local.properties / iOS Config.local.xcconfig (with $() escaping)
TOLO_FIREBASE_PROJECT_ID=tolo-staging-9acec
TOLO_FIREBASE_APP_ID=<app id for this platform>
TOLO_FIREBASE_API_KEY=<api key>
TOLO_FIREBASE_SENDER_ID=742483075689
TOLO_FIREBASE_USE_EMULATOR=NO
```

On iOS, `FirebaseCore` requires an app ID registered for the iOS bundle; a web
app ID is rejected. Android accepts the web app ID, but a registered Android app
ID is preferable.

The app signs in through the IdP with Authorization Code + PKCE. It does not read
access tokens from build configuration. The current tenant is resolved from the
tenant URL, and the event access token is issued when an event is selected.

### Firebase / Firestore realtime delivery notifications (iOS)

The iOS app listens to `deliveryNotifications/{eventId}` in Firestore. The
backend issues a Firebase custom token through
`tolo.realtime.v1.RealtimeFetchService/IssueFirestoreToken`, and the app signs in
with it before starting the snapshot listener. The event access token is
refreshed before it expires so token reissue keeps working.

Firebase settings are injected through `Info.plist` from these xcconfig values:

```properties
TOLO_FIREBASE_PROJECT_ID=
TOLO_FIREBASE_APP_ID=
TOLO_FIREBASE_API_KEY=
TOLO_FIREBASE_SENDER_ID=
TOLO_FIREBASE_USE_EMULATOR=
TOLO_FIREBASE_EMULATOR_HOST=
TOLO_FIREBASE_FIRESTORE_PORT=
TOLO_FIREBASE_AUTH_PORT=
```

Local builds fall back to the emulator defaults (`projectId=demo-tolo`,
`127.0.0.1`, Firestore `8081`, Auth `9099`, dummy app ID / API key / sender ID).
The committed `Config.xcconfig` intentionally contains empty defaults. Put
staging or production Firebase values in `Config.local.xcconfig` or inject them
from CI, and set `TOLO_FIREBASE_USE_EMULATOR=NO` for those environments. The
Firebase project must match the project used by the realtime backend that signs
the custom tokens.

To try the iOS listener with the Firebase Emulator Suite:

1. Start the emulators, including the Emulator UI:

   ```sh
   firebase emulators:start --project demo-tolo --only auth,firestore
   ```

2. Start the local backend with its Firebase emulator settings so
   `IssueFirestoreToken` signs tokens for `demo-tolo`.
3. Run the iOS app, sign in, and select an event.
4. In the Emulator UI (`http://127.0.0.1:4000/firestore`), create or update
   `deliveryNotifications/{eventId}` with a string field `latestDeliveryId`.
   Changing the value should refresh the operations data in the app.
5. For a physical device, set `TOLO_FIREBASE_EMULATOR_HOST` to the Mac's LAN IP
   in `Config.local.xcconfig` and allow the local network permission prompt.
   The Firebase emulators must listen on an address reachable from the device.

The app does not log Firebase custom tokens or event access tokens. When
debugging, look for the `FirestoreDeliveryWatcher` and
`FirestoreOperationsChangeNotifier` categories instead.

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