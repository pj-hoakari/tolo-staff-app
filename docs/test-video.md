# テスト動画（Test Video）

`.github/workflows/test-video.yml` は、プルリクエストの UI 操作を iOS / Android の実機に近い環境で録画し、GitHub Actions の Artifact として保存するワークフローです。Issue #54 の「テスト動画」に対応します。

## 実行条件

`pull_request` の `opened` / `synchronize` / `reopened` / `labeled` と、手動実行の `workflow_dispatch` で起動します。

| 対象 | 条件 |
| --- | --- |
| `main` 向けプルリクエスト | 常に実行（ラベル不要。無関係なラベルの追加イベントだけは実行しない） |
| `develop` 向けプルリクエスト | `test-video` ラベルが付いている場合のみ実行 |
| `workflow_dispatch` | 手動で実行（base ブランチ・ラベル不問） |

`develop` 向けでは、次のように動作します。

- ラベル付きで PR を作成・更新・再オープンしたときは実行する。
- `labeled` イベントでは、`test-video` ラベルが追加されたときだけ実行する。無関係なラベルの追加や、ラベルの削除では実行しない。
- すでに `test-video` が付いている PR に別のラベルを追加しても再実行しない。

`test-video` ラベルがリポジトリに存在しない場合は、リポジトリ管理者が作成してから PR に付与してください。

同じ PR（または手動実行の ref）でワークフローが重複起動した場合は、`concurrency` により古い実行をキャンセルし、最新の実行だけを残します。

## ジョブと Artifact

各ジョブは録画とテストを同時に行い、テスト終了後に動画を Artifact としてアップロードします。

録画は OS のホーム画面を映さないよう、アプリを起動して画面を準備できてから開始します。各プラットフォームとも、1 回のアプリ起動・1 本のテストフローで操作を最後まで通し、録画中に OS のホーム画面へ戻りません。

| プラットフォーム | ランナー | 実行内容 | Artifact 名 | 動画ファイル |
| --- | --- | --- | --- | --- |
| iOS | `macos-latest` | `xcodebuild build-for-testing` の後、アプリをシミュレータへインストールして `xcodebuild test-without-building` をバックグラウンドで開始。アプリはホーム画面を表示した状態で同期用ファイルを待つので、`xcrun simctl io <udid> recordVideo --codec=h264` を開始してから同期を解除し、`SampleScenarioTests.testFullOperationFlow` を実行 | `ios-test-video` | `build/test-video/ios/ios-ui-test-video.mp4` |
| Android | `ubuntu-latest` | Android SDK platform 37.1 と API 36 の `google_apis` x86_64 システムイメージを導入し、テスト APK をビルド・インストールしてから 720x1280 / 320dpi に設定したヘッドレスエミュレータで `adb shell am instrument` を実行。テストアプリが画面を表示して待機したことを確認して `adb shell screenrecord` を開始し、同期を解除して `ToloStaffAndroidRecordingTest.fullAppOperationFlow` を実行 | `android-test-video` | `build/test-video/android/android-instrumentation-test-video.mp4` |

Artifact には動画に加えて録画ログ、iOS のテストログ、Android の instrumentation ログやエミュレータログも含まれます。Artifact 名はプラットフォームごとに固定なので、同じワークフロー実行内でも取り違えません。

iOS ジョブは Kotlin Multiplatform のフレームワークをビルドするため JDK 21 と Gradle をセットアップします。シミュレータ向けビルドでは `CODE_SIGNING_ALLOWED=NO` を指定しません（Keychain が使えなくなるため）。

Android ジョブでは録画前に `./gradlew :androidApp:assembleDebug :androidApp:assembleDebugAndroidTest` で APK をビルドします。エミュレータは描画負荷を抑えて滑らかに録画するため 720x1280 / 320dpi のコンパクトな画面に設定します。Compose テストのクロックは描画フレームごとに進むため、ソフトウェア描画でフレームレートが落ちる CI 上でもアニメーションがスローに見えないよう `animator_duration_scale` を `0.5` にしています。録画テスト側では Compose のアニメーション完了を待ってから短い間隔（約 300ms）だけ画面を見せて次の操作へ進みます。固定の長い待機は入れません。

## 動画のダウンロード

1. GitHub の Actions タブから該当する `Test Video` の実行を開く。
2. 実行ページ下部の Artifacts から `ios-test-video` または `android-test-video` をダウンロードする。
3. ZIP を展開し、`ios-ui-test-video.mp4` または `android-instrumentation-test-video.mp4` を再生する。

GitHub CLI を使う場合は次のように取得できます。

```bash
gh run download <run-id> -n ios-test-video
gh run download <run-id> -n android-test-video
```

## PR への動画リンクコメント

`ios` / `android` ジョブの完了後、`comment-video-links` ジョブが pull request に動画リンクのコメントを投稿します。

- 各プラットフォームの Artifact（`ios-test-video` / `android-test-video`）へのダウンロードリンクと、ジョブの結果を表示します。
- テストが失敗した場合や片方の Artifact が生成されなかった場合も、`if: always()` でコメントを投稿します。Artifact が存在しないプラットフォームは「生成されませんでした」と表示します。
- `workflow_dispatch` では pull request がないためコメントしません。
- 同じ PR で再実行した場合は、`<!-- test-video-links -->` マーカーの付いた既存コメント（`github-actions[bot]` によるもの）を更新し、コメントを増やしません。
- フォークからの pull request では `GITHUB_TOKEN` が読み取り専用になるため、コメントを投稿できません。

## テストが失敗した場合

録画停止と Artifact アップロードは `if: always()` で実行されるため、テストが失敗しても録画ファイルは Artifact から確認できます。テスト自体の終了コードは保持され、テスト失敗時はジョブも失敗します。録画ファイルが作成されなかった場合や空だった場合もジョブを失敗させます。

Android の `screenrecord` は `--time-limit 180` を指定しています。テストが 180 秒を超えた場合は録画が途中で終了しますが、ファイルは正常に確定されます。

## テスト専用フィクスチャ

録画はバックエンドやログイン状態に依存せず、毎回同じ UI 操作を再現できるフィクスチャで実行します。フィクスチャはテスト起動時だけ有効で、通常起動時の動作は変わりません。

### iOS

- UI テストはアプリを `--uitesting` 引数付きで起動します。
- `--uitesting` がある場合、`iOSApp.swift` は Firebase と Koin の初期化をスキップし、`ContentView` は `UITestAppShellView` を表示します。`UITestAppShellView` は `SharedLogic` の UI モデルでサンプル状態を持ち、タブ切り替え、指示詳細・スレッド、報告詳細・スレッド、報告下書き・送信、連絡先の戻る操作を再現します。
- 引数がない通常起動では従来どおり `SessionRootView` が表示されます。
- 録画対象は `iosApp/iosAppUITests/SampleScenarioTests.swift` の `testFullOperationFlow` 1 本です。アプリは 1 回だけ起動し、ホーム → 指示 → 報告 → 連絡先 → ホームの順に全操作を連続して実行します。要素の待機は短い間隔でポーリングし、画面遷移後だけアニメーション分を待つことで、録画に長い静止時間が入らないようにしています。
- 録画ワークフローはアプリの Documents に `recording-sync` を置いて起動します。アプリはホーム画面を表示したまま `recording-launched` を書いて待機し、`recordVideo` 開始後に `recording-started` で同期を解除すると `recording_ready_indicator` が現れ、テストが操作を開始します。通常起動や通常のテスト実行ではこれらのファイルがないため待機しません。

### Android

- `androidApp/src/androidTest/kotlin/dev/usbharu/tolo_staff/ToloStaffAndroidRecordingTest.kt` が録画用の `fullAppOperationFlow` を実行します。`ToloStaffAndroidContent` にテスト用の `AppShellUiState` を渡し、ホーム（配置アクション・関連連絡）、報告（下書き・送信・関連報告・スレッド）、連絡先（新規連絡・宛先選択・スレッド）、指示（詳細・スレッド・戻る）の操作を 1 回の Activity 起動で連続して実行します。
- テスト用の状態とコールバックは `ToloStaffTestState.kt` にまとめ、既存の `ToloStaffAndroidContentTest.kt` からも利用します。
- 既存テストを実行するため、`ToloStaffAndroidContent` の初回ナビゲーションを NavController の準備完了後に実行するよう修正し、`ReportsScreen` に `report_type_queue` の semantics と LazyColumn の一意なキーを追加しています。これらはテスト用の識別子とクラッシュ防止で、表示内容は変えていません。
- テスト側も、状態を再コンポーズ後も保持する `remember`、システム戻る操作の UI スレッド実行、重複する「指示詳細」文言に依存しない一意な識別子での確認に修正しています。
- 録画モード（instrumentation 引数 `toloRecordingMode=true`）ではアプリが `files/recording-launched` を書いて `files/recording-started` を待ちます。ワークフローは `adb shell run-as` でファイルを確認・作成し、`screenrecord` の開始と操作の開始を同期します。操作完了時は `files/recording-finished` を書いて録画をすぐ停止するため、最後の画面が長く残りません。各操作後は Compose とシステム UI が落ち着くまで待ってから約 300ms の間隔で次へ進み、操作が速すぎず遅すぎないテンポにしています。

## ローカルでの確認

```bash
# iOS UI テスト（シミュレータ名は環境に合わせる）
xcodebuild test \
  -project iosApp/iosApp.xcodeproj \
  -scheme iosApp \
  -configuration Debug \
  -destination 'platform=iOS Simulator,name=iPhone 17 Pro' \
  -only-testing:iosAppUITests

# Android instrumentation テスト（エミュレータ起動後）
./gradlew :androidApp:connectedDebugAndroidTest --stacktrace
```

## 注意点

- iOS シミュレータは利用可能な最新 iOS ランタイムの通常の iPhone を自動選択します。複数ディスプレイを持つ折りたたみ型シミュレータ（名前が `Duo` / `Fold` を含むもの）は、画面録画の対象選択が曖昧になるため通常は避けます。
- Android エミュレータは GitHub ホストランナーの KVM を利用します。`platforms;android-37.1` と `system-images;android-36;google_apis;x86_64` のダウンロードに時間がかかる場合があります。
- Android の録画は `adb shell am instrument` を直接実行するため、Gradle の JUnit XML レポートは生成されません。失敗時は `build/test-video/android/instrumentation.log` を確認してください。
- 録画用の同期ファイルはアプリのデータ領域（iOS は Documents、Android は `files/`）に一時的に作成し、終了時に削除します。
- ワークフロー内の GitHub Actions はすべてコミット SHA で固定しています。更新する場合はバージョンコメントも合わせて更新してください。
