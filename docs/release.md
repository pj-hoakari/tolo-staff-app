# リリース

`main` への pull request がマージされると `.github/workflows/release.yml` が実行され、GitHub Releases に新しいリリースを作成する。

## バージョンとタグ

semver は使わず、Asia/Tokyo の日付とその日の連番で付ける。

- バージョン: `YYYY.MM.DD.N`（例: `2026.12.17.1`）
- タグ: `vYYYY.MM.DD.N`
- 同じ日付の既存タグの最大連番 + 1 を使う（1 日あたり最大 99）
- Android: `versionName` = `YYYY.MM.DD.N`、`versionCode` = `YYYYMMDD * 100 + N`
- iOS: `MARKETING_VERSION` = `YYYY.MM.DD`、`CURRENT_PROJECT_VERSION` = `N`

## 成果物

リリースには次の 2 ファイルが添付される。

- `ToloStaff-YYYY.MM.DD.N.apk`（署名済み release APK）
- `ToloStaff-YYYY.MM.DD.N.ipa`（署名済み IPA）

ビルド成果物は `scripts/configure-release-env.sh` が環境変数から生成した `local.properties` / `iosApp/Configuration/Config.local.xcconfig` を使ってビルドされる。どちらのファイルも git 管理外。

## 必要な GitHub Actions secrets

### 共通

| Secret | 内容 |
| --- | --- |
| `TOLO_ENVIRONMENT_ID` | 環境 ID（`prod`） |
| `TOLO_STACK_URL` | テナント URL |
| `TOLO_FIREBASE_PROJECT_ID` | Firebase プロジェクト ID |
| `TOLO_FIREBASE_SENDER_ID` | Firebase sender ID |
| `TOLO_STACK_GATEWAY_URL` | gateway URL（任意。空なら導出） |
| `TOLO_STACK_ISSUER_URL` | issuer URL（任意。空なら導出） |
| `TOLO_STACK_RESOURCE_BASE_URL` | resource base URL（任意。空なら導出） |

### Android

| Secret | 内容 |
| --- | --- |
| `ANDROID_FIREBASE_APP_ID` | Android アプリの Firebase app ID |
| `ANDROID_FIREBASE_API_KEY` | Android アプリの Firebase API key |
| `ANDROID_KEYSTORE_BASE64` | リリース用 keystore を base64 エンコードしたもの |
| `ANDROID_KEYSTORE_PASSWORD` | keystore のパスワード |
| `ANDROID_KEY_ALIAS` | 署名キーのエイリアス |
| `ANDROID_KEY_PASSWORD` | 署名キーのパスワード |

### iOS

| Secret | 内容 |
| --- | --- |
| `IOS_FIREBASE_APP_ID` | iOS アプリの Firebase app ID |
| `IOS_FIREBASE_API_KEY` | iOS アプリの Firebase API key |
| `APPLE_TEAM_ID` | Apple Developer Team ID |
| `IOS_SIGNING_CERTIFICATE_P12_BASE64` | 署名証明書（p12）を base64 エンコードしたもの |
| `IOS_SIGNING_CERTIFICATE_PASSWORD` | 署名証明書（p12）のパスワード |
| `IOS_PROVISIONING_PROFILE_BASE64` | provisioning profile を base64 エンコードしたもの |
| `IOS_PROVISIONING_PROFILE_NAME` | provisioning profile 名 |

- iOS の provisioning profile は `dev.usbharu.tolostaff.ToloStaff` 用のもので、Push Notifications を含むものを用意する。アプリが `aps-environment` entitlement を要求するため、含まない profile では署名に失敗する。App ID で Push Notifications を有効にした後に profile を作り直し、`IOS_PROVISIONING_PROFILE_BASE64` を更新する。
- `.ipa` のエクスポート方法は任意のリポジトリ変数 `IOS_EXPORT_METHOD` で変更できる（既定は `release-testing`）。署名 identity は任意のリポジトリ変数 `IOS_CODE_SIGN_IDENTITY`（既定は `Apple Distribution`）。
- `IOS_EXPORT_METHOD=debugging` かつ `IOS_CODE_SIGN_IDENTITY=Apple Development` の実機デバッグ配布では、Xcode-managed の開発用 provisioning profile に合わせて自動署名（`IOS_SIGNING_STYLE=automatic`）で archive / export する。インストールできるのは profile に登録された端末のみで、profile の有効期限に注意する。
- 上記以外の配布用ビルドは手動署名（`IOS_SIGNING_STYLE=manual`）で、ExportOptions の `provisioningProfiles` に profile 名を指定する。
- base64 値は改行を含まない形で Secret に登録する。
- ビルドに必要な Secret が不足している場合は、ビルド開始前の事前チェックで欠けている Secret 名を列挙して失敗する。
- リリース作成が途中で失敗してタグや下書きリリースだけが残った場合は、既存のタグ・リリースを再利用せずエラーになる。残ったタグ・リリースを削除するか、再実行して次の連番で作成する。
