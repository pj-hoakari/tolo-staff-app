# ToloStaff

Android / iOS のスタッフアプリ（Kotlin Multiplatform）。

## ローカル起動

`tolo` リポジトリでスタックを起動する。

```bash
cd ../tolo
task local:up
task local:status
```

`task local:status` に出る URL を各プラットフォームの設定に使う。URL は起動ごとに変わる。

### iOS

`iosApp/Configuration/Config.local.xcconfig`（git 管理外）に書く。

```properties
TOLO_ENVIRONMENT_ID=local
TOLO_STACK_URL=https:/$()/<tunnel-host>
TOLO_STACK_RESOURCE_BASE_URL=https:/$()/api.example.com
TOLO_FIREBASE_USE_EMULATOR=YES
TOLO_FIREBASE_EMULATOR_HOST=127.0.0.1
TOLO_FIREBASE_FIRESTORE_PORT=18181
TOLO_FIREBASE_AUTH_PORT=19199
```

Xcode で `iosApp/iosApp.xcodeproj` を開いて実行する。`127.0.0.1` は iOS シミュレータ用。実機では Mac の LAN IP を指定する。

iOS シミュレータ向けのビルドでは `CODE_SIGNING_ALLOWED=NO` を付けず、署名を有効のままにする。署名を無効にすると Keychain が使えずログインできない。

### Android

`local.properties` に書く。

```properties
tolo.environmentId=local
tolo.stack.url=https\://<tunnel-host>
tolo.stack.resourceBaseUrl=https\://api.example.com
tolo.firebase.useEmulator=YES
tolo.firebase.emulatorHost=10.0.2.2
tolo.firebase.firestorePort=18181
tolo.firebase.authPort=19199
```

`10.0.2.2` は Android エミュレータから Mac を指す。

## staging / prod

接続先は `TOLO_STACK_URL` / `tolo.stack.url` にテナント URL を設定する。`staging` と `prod` はどちらも tenant サブドメイン型のスタックとして解決する。`prod` は Firebase に本番プロジェクトを使う。

### prod のテナント導出値

`prod` 環境では、テナント URL の先頭ラベルをサブドメイン、残りをルートドメインとして gateway / issuer / resource base を導出する。テナント URL を `https://<tenant>.<root-domain>` とした場合の導出値は次のとおり。

| 項目 | 値 |
| --- | --- |
| tenant URL | `https://<tenant>.<root-domain>` |
| tenant subdomain | `<tenant>` |
| gateway URL | `https://api.<root-domain>` |
| issuer URL | `https://auth.<root-domain>` |
| resource base URL | `https://api.<root-domain>` |

- `resourceBaseUrl` は gateway と同じ `https://api.<root-domain>` に合わせる。異なるホストを指定すると IdP の authorize / token exchange が `invalid_target` を返すことがある。
- OIDC クライアントは `tolo-staff-mobile`、redirect URI は `dev.usbharu.tolostaff:/oauth2redirect` をアプリ側で使用する。
- tenant ID と event ID は設定しない。tenant URL からサブドメイン解決し、ログイン後に所属イベントを取得する。
- Firebase は本番プロジェクトのクライアント設定を使う。プロジェクト ID / アプリ ID / API key / sender ID の実値は git 管理外の設定ファイルだけに書き、リポジトリへコミットしない。

### 設定キー

| 用途 | iOS (`Config.local.xcconfig`) | Android (`local.properties`) | prod での値 |
| --- | --- | --- | --- |
| 環境 | `TOLO_ENVIRONMENT_ID` | `tolo.environmentId` | `prod` |
| tenant URL | `TOLO_STACK_URL` | `tolo.stack.url` | `https://<tenant>.<root-domain>` |
| gateway URL（任意） | `TOLO_STACK_GATEWAY_URL` | `tolo.stack.gatewayUrl` | 空なら導出。指定する場合は `https://api.<root-domain>` |
| issuer URL（任意） | `TOLO_STACK_ISSUER_URL` | `tolo.stack.issuerUrl` | 空なら導出。指定する場合は `https://auth.<root-domain>` |
| resource base URL（任意） | `TOLO_STACK_RESOURCE_BASE_URL` | `tolo.stack.resourceBaseUrl` | 空なら導出。指定する場合は `https://api.<root-domain>` |
| Firebase プロジェクト | `TOLO_FIREBASE_PROJECT_ID` | `tolo.firebase.projectId` | 本番プロジェクトの値 |
| Firebase アプリ ID | `TOLO_FIREBASE_APP_ID` | `tolo.firebase.appId` | 各プラットフォームの本番アプリの値 |
| Firebase API key | `TOLO_FIREBASE_API_KEY` | `tolo.firebase.apiKey` | 本番プロジェクトの値 |
| Firebase sender ID | `TOLO_FIREBASE_SENDER_ID` | `tolo.firebase.senderId` | 本番プロジェクトの値 |
| Firebase Emulator を使うか | `TOLO_FIREBASE_USE_EMULATOR` | `tolo.firebase.useEmulator` | `NO` |
| Firebase Emulator host（local 用） | `TOLO_FIREBASE_EMULATOR_HOST` | `tolo.firebase.emulatorHost` | 未使用 |
| Firestore port（local 用） | `TOLO_FIREBASE_FIRESTORE_PORT` | `tolo.firebase.firestorePort` | 未使用 |
| Firebase Auth port（local 用） | `TOLO_FIREBASE_AUTH_PORT` | `tolo.firebase.authPort` | 未使用 |

gateway / issuer / resource base は空欄ならテナント URL から導出される。値を入れる場合も上記の導出値と一致させる。

#### iOS（`iosApp/Configuration/Config.local.xcconfig`）

xcconfig では `//` がコメント開始になるため、URL は `https:/$()/host` の形で書く。`https://host` と書くと値が途中で切れ、起動時に Koin の DI が URL 解析で失敗する。

```properties
TOLO_ENVIRONMENT_ID=prod
TOLO_STACK_URL=https:/$()/<tenant>.<root-domain>
TOLO_FIREBASE_USE_EMULATOR=NO
TOLO_FIREBASE_PROJECT_ID=<Firebase project ID>
TOLO_FIREBASE_APP_ID=<iOS app ID>
TOLO_FIREBASE_API_KEY=<Firebase API key>
TOLO_FIREBASE_SENDER_ID=<Firebase sender ID>
```

gateway / issuer / resource base を明示する場合は、それぞれ `TOLO_STACK_GATEWAY_URL=https:/$()/api.<root-domain>`、`TOLO_STACK_ISSUER_URL=https:/$()/auth.<root-domain>`、`TOLO_STACK_RESOURCE_BASE_URL=https:/$()/api.<root-domain>` を書く。空欄のままでも導出される。iOS の Firebase アプリ ID は iOS 用に登録したアプリのものを使う。

#### Android（`local.properties`）

```properties
tolo.environmentId=prod
tolo.stack.url=https\://<tenant>.<root-domain>
tolo.firebase.useEmulator=NO
tolo.firebase.projectId=<Firebase project ID>
tolo.firebase.appId=<Android app ID>
tolo.firebase.apiKey=<Firebase API key>
tolo.firebase.senderId=<Firebase sender ID>
```

gateway / issuer / resource base を明示する場合は、それぞれ `tolo.stack.gatewayUrl=https\://api.<root-domain>`、`tolo.stack.issuerUrl=https\://auth.<root-domain>`、`tolo.stack.resourceBaseUrl=https\://api.<root-domain>` を書く。空欄のままでも導出される。

`local.properties` と `iosApp/Configuration/Config.local.xcconfig` はどちらも git 管理外。実値や秘密値を書いてもコミットされないよう、`git status` を確認してからコミットする。

## プッシュ通知

アプリを閉じている間の提案の通知には FCM を使う。Firebase Emulator は FCM に対応していないため、受信を確認するには実在の Firebase プロジェクトの値を設定する。ダミーの設定ではトークンの取得に失敗してログに記録されるが、ログインや他の機能は使える。

- Android: Google Play 開発者サービスが入った端末かエミュレータを使う。
- iOS: Apple Developer で App ID `dev.usbharu.tolostaff.ToloStaff` の Push Notifications を有効にし、APNs 認証キーを Firebase コンソールの Cloud Messaging に登録する。
- iOS の `TOLO_FIREBASE_API_KEY` は、`A` で始まる 39 文字でなければ起動時にクラッシュする。ローカルで Firebase Emulator だけを使う場合は空のままにする。

## テスト

```bash
./gradlew :sharedLogic:jvmTest :sharedLogic:testAndroidHostTest :sharedLogic:iosSimulatorArm64Test
./gradlew :androidApp:testDebugUnitTest :androidApp:lintDebug :androidApp:assembleDebug
xcodebuild test -project iosApp/iosApp.xcodeproj -scheme iosApp -destination 'platform=iOS Simulator,name=iPhone 16' -only-testing:iosAppTests
```

## モジュール構成

- `androidApp/`: Android アプリ（Jetpack Compose UI）
- `iosApp/`: iOS アプリ（SwiftUI）
- `sharedLogic/`: 共通ビジネスロジック
