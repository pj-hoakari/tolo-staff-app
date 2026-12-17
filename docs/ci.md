# CI とブランチ運用

## ブランチ

- `develop`: 開発用のデフォルトブランチ。機能ブランチから `develop` へ PR を作成する。
- `main`: リリース用ブランチ。`develop` から `main` へ PR をマージするとリリースワークフローが実行される。
- `develop` と `main` はどちらも PR 経由の変更を必須とするルールセットで保護されている。

## CI ワークフロー

`.github/workflows/ci.yml` は `develop` / `main` への pull request と push、および手動実行（`workflow_dispatch`）で動く。

- `android`（ubuntu-latest）
  - JDK 21 と Gradle キャッシュをセットアップ
  - Android SDK platform 37.1 を用意
  - `./gradlew :sharedLogic:jvmTest :sharedLogic:testAndroidHostTest :sharedUI:testAndroidHostTest :androidApp:assembleDebug --stacktrace`
- `ios`（macos-latest）
  - JDK 21 と Gradle キャッシュをセットアップ
  - `./gradlew :sharedLogic:iosSimulatorArm64Test --stacktrace`
  - `xcodebuild` で iOS Simulator 向け Debug ビルド

`.github/workflows/actionlint.yml` は pull request で GitHub Actions のワークフロー定義を actionlint で検証する。

## Android リリースビルド

`androidApp/build.gradle.kts` は環境変数でリリースのバージョンと署名を制御する。通常のローカルビルドでは未設定のまま動作する。

- `TOLO_RELEASE_VERSION`: `versionName`（未設定時は `1.0`）
- `TOLO_VERSION_CODE`: `versionCode`（未設定時は `1`）
- `ANDROID_KEYSTORE_PATH` / `ANDROID_KEYSTORE_PASSWORD` / `ANDROID_KEY_ALIAS` / `ANDROID_KEY_PASSWORD`: 4 つすべて設定された場合だけ release ビルドに署名設定を使う
