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

### staging / prod

接続先は `TOLO_STACK_URL` / `tolo.stack.url` にテナント URL を設定する。`prod` は `staging` と同じサブドメイン型のスタックとして解決し、Firebase は本番プロジェクトを使う。

```properties
TOLO_ENVIRONMENT_ID=prod
TOLO_STACK_URL=https:/$()/<tenant>.<root>
TOLO_STACK_RESOURCE_BASE_URL=https:/$()/<resource-host>
TOLO_FIREBASE_USE_EMULATOR=NO
```

## テスト

```bash
./gradlew :sharedLogic:testAndroidHostTest :sharedLogic:iosSimulatorArm64Test
```
