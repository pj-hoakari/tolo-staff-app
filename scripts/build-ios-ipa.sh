#!/usr/bin/env bash
set -euo pipefail

# Archives and exports a signed release IPA for ToloStaff.
#
# Usage:
#   scripts/build-ios-ipa.sh <output-ipa-path>
#   OUTPUT_IPA=<output-ipa-path> scripts/build-ios-ipa.sh
#
# Required environment variables (values are never printed):
#   APPLE_TEAM_ID
#   IOS_SIGNING_CERTIFICATE_P12_BASE64
#   IOS_SIGNING_CERTIFICATE_PASSWORD
#   IOS_PROVISIONING_PROFILE_BASE64
#   TOLO_RELEASE_MARKETING_VERSION   (for example 2026.12.17)
#   TOLO_RELEASE_BUILD_NUMBER        (for example 1)
#
# Optional environment variables:
#   IOS_PROVISIONING_PROFILE_NAME    (derived from the decoded profile if unset)
#   IOS_EXPORT_METHOD                (default: release-testing)
#   IOS_CODE_SIGN_IDENTITY           (default: Apple Distribution)
#   IOS_SIGNING_STYLE                (default: automatic for debugging + Apple Development, otherwise manual)
#   OUTPUT_IPA                       (used when no positional argument is given)
#   JAVA_HOME                        (JDK 21 recommended; detected via java_home if unset)

usage() {
  echo "usage: scripts/build-ios-ipa.sh <output-ipa-path>" >&2
  echo "   or: OUTPUT_IPA=<output-ipa-path> scripts/build-ios-ipa.sh" >&2
}

if (( $# > 1 )); then
  usage
  exit 2
fi

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/.." && pwd)"

OUTPUT_IPA="${1:-${OUTPUT_IPA:-}}"
if [[ -z "$OUTPUT_IPA" ]]; then
  usage
  exit 2
fi
if [[ "$OUTPUT_IPA" != /* ]]; then
  OUTPUT_IPA="$PWD/$OUTPUT_IPA"
fi

IOS_EXPORT_METHOD="${IOS_EXPORT_METHOD:-release-testing}"
IOS_CODE_SIGN_IDENTITY="${IOS_CODE_SIGN_IDENTITY:-Apple Distribution}"
IOS_PROVISIONING_PROFILE_NAME="${IOS_PROVISIONING_PROFILE_NAME:-}"
if [[ -z "${IOS_SIGNING_STYLE:-}" ]]; then
  if [[ "$IOS_EXPORT_METHOD" == "debugging" && "$IOS_CODE_SIGN_IDENTITY" == "Apple Development" ]]; then
    IOS_SIGNING_STYLE="automatic"
  else
    IOS_SIGNING_STYLE="manual"
  fi
fi

missing=()
for var_name in \
  APPLE_TEAM_ID \
  IOS_SIGNING_CERTIFICATE_P12_BASE64 \
  IOS_SIGNING_CERTIFICATE_PASSWORD \
  IOS_PROVISIONING_PROFILE_BASE64 \
  TOLO_RELEASE_MARKETING_VERSION \
  TOLO_RELEASE_BUILD_NUMBER; do
  if [[ -z "${!var_name:-}" ]]; then
    missing+=("$var_name")
  fi
done

if (( ${#missing[@]} > 0 )); then
  echo "error: missing required environment variables: ${missing[*]}" >&2
  exit 1
fi

validate_single_line() {
  local name="$1"
  local value="$2"
  if [[ "$value" == *$'\n'* || "$value" == *$'\r'* ]]; then
    echo "error: $name must not contain newline characters" >&2
    exit 1
  fi
}

validate_single_line APPLE_TEAM_ID "$APPLE_TEAM_ID"
validate_single_line IOS_EXPORT_METHOD "$IOS_EXPORT_METHOD"
validate_single_line IOS_CODE_SIGN_IDENTITY "$IOS_CODE_SIGN_IDENTITY"
validate_single_line IOS_SIGNING_STYLE "$IOS_SIGNING_STYLE"
validate_single_line IOS_PROVISIONING_PROFILE_NAME "$IOS_PROVISIONING_PROFILE_NAME"
validate_single_line TOLO_RELEASE_MARKETING_VERSION "$TOLO_RELEASE_MARKETING_VERSION"
validate_single_line TOLO_RELEASE_BUILD_NUMBER "$TOLO_RELEASE_BUILD_NUMBER"

case "$IOS_SIGNING_STYLE" in
  automatic|manual) ;;
  *)
    echo "error: IOS_SIGNING_STYLE must be 'automatic' or 'manual'" >&2
    exit 1
    ;;
esac

IOS_CONFIG_PATH="$REPO_ROOT/iosApp/Configuration/Config.local.xcconfig"
if [[ ! -f "$IOS_CONFIG_PATH" || ! -r "$IOS_CONFIG_PATH" || ! -s "$IOS_CONFIG_PATH" ]]; then
  echo "error: iosApp/Configuration/Config.local.xcconfig is missing, unreadable, or empty; run scripts/configure-release-env.sh first" >&2
  exit 1
fi

for tool in base64 plutil python3 security xcodebuild; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "error: required tool not found in PATH: $tool" >&2
    exit 1
  fi
done

if [[ -z "${HOME:-}" ]]; then
  echo "error: HOME is not set" >&2
  exit 1
fi

if [[ -n "${JAVA_HOME:-}" ]]; then
  if [[ ! -x "$JAVA_HOME/bin/java" ]]; then
    echo "error: JAVA_HOME does not contain an executable bin/java: $JAVA_HOME" >&2
    exit 1
  fi
else
  detected_java_home=""
  if [[ -x /usr/libexec/java_home ]]; then
    detected_java_home="$(/usr/libexec/java_home -v 21 2>/dev/null || true)"
    if [[ -z "$detected_java_home" ]]; then
      detected_java_home="$(/usr/libexec/java_home 2>/dev/null || true)"
    fi
  fi
  if [[ -z "$detected_java_home" ]]; then
    echo "error: JAVA_HOME is not set and no JDK was found; set JAVA_HOME to a JDK (JDK 21 recommended)" >&2
    exit 1
  fi
  JAVA_HOME="$detected_java_home"
fi
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"

WORK_DIR=""
KEYCHAIN_PATH=""
KEYCHAIN_PASSWORD=""
KEYCHAIN_CREATED=0
KEYCHAIN_ADDED=0
ORIGINAL_KEYCHAINS=()
PROFILE_INSTALLED_PATHS=()
PROFILE_BACKUP_PATHS=()
PROFILE_EXISTED_FLAGS=()

cleanup() {
  local status=$?
  set +e

  if [[ "$KEYCHAIN_ADDED" == "1" && -n "$KEYCHAIN_PATH" ]]; then
    if (( ${#ORIGINAL_KEYCHAINS[@]} > 0 )); then
      if ! security list-keychains -d user -s "${ORIGINAL_KEYCHAINS[@]}" >/dev/null 2>&1; then
        echo "warning: failed to restore keychain search list" >&2
      fi
    else
      if ! security list-keychains -d user -s >/dev/null 2>&1; then
        echo "warning: failed to restore keychain search list" >&2
      fi
    fi
  fi

  if [[ "$KEYCHAIN_CREATED" == "1" && -n "$KEYCHAIN_PATH" ]]; then
    if ! security delete-keychain "$KEYCHAIN_PATH" >/dev/null 2>&1; then
      echo "warning: failed to delete temporary keychain" >&2
    fi
  fi

  if (( ${#PROFILE_INSTALLED_PATHS[@]} > 0 )); then
    local profile_index
    for (( profile_index = 0; profile_index < ${#PROFILE_INSTALLED_PATHS[@]}; profile_index++ )); do
      local installed_path="${PROFILE_INSTALLED_PATHS[$profile_index]}"
      local backup_path="${PROFILE_BACKUP_PATHS[$profile_index]}"
      if [[ "${PROFILE_EXISTED_FLAGS[$profile_index]}" == "1" && -n "$backup_path" && -f "$backup_path" ]]; then
        if ! cp -p "$backup_path" "$installed_path"; then
          echo "warning: failed to restore existing provisioning profile at $installed_path" >&2
        fi
      else
        if ! rm -f "$installed_path"; then
          echo "warning: failed to remove installed provisioning profile at $installed_path" >&2
        fi
      fi
    done
  fi

  if [[ -n "$WORK_DIR" && -d "$WORK_DIR" ]]; then
    if ! rm -rf "$WORK_DIR"; then
      echo "warning: failed to remove temporary build directory" >&2
    fi
  fi

  exit "$status"
}
trap cleanup EXIT

WORK_BASE="${RUNNER_TEMP:-${TMPDIR:-/tmp}}"
mkdir -p -- "$WORK_BASE"
WORK_DIR="$(mktemp -d "${WORK_BASE%/}/tolostaff-ios-release.XXXXXX")"
chmod 700 "$WORK_DIR"

decode_base64_to_file() {
  local var_name="$1"
  local destination="$2"
  local encoded="${!var_name}"
  printf '%s' "$encoded" | tr -d '[:space:]' | base64 --decode > "$destination"
  if [[ ! -s "$destination" ]]; then
    echo "error: decoded $var_name is empty" >&2
    exit 1
  fi
}

CERT_P12_PATH="$WORK_DIR/signing-certificate.p12"
decode_base64_to_file IOS_SIGNING_CERTIFICATE_P12_BASE64 "$CERT_P12_PATH"

PROFILE_PATH="$WORK_DIR/profile.mobileprovision"
decode_base64_to_file IOS_PROVISIONING_PROFILE_BASE64 "$PROFILE_PATH"

PROFILE_PLIST_PATH="$WORK_DIR/profile.plist"
security cms -D -i "$PROFILE_PATH" > "$PROFILE_PLIST_PATH"

if ! PROFILE_UUID="$(plutil -extract UUID raw -o - "$PROFILE_PLIST_PATH" 2>/dev/null)"; then
  echo "error: could not read UUID from provisioning profile" >&2
  exit 1
fi
if [[ ! "$PROFILE_UUID" =~ ^[A-Za-z0-9-]+$ ]]; then
  echo "error: provisioning profile UUID contains unexpected characters" >&2
  exit 1
fi

if [[ -n "$IOS_PROVISIONING_PROFILE_NAME" ]]; then
  PROFILE_NAME="$IOS_PROVISIONING_PROFILE_NAME"
else
  if ! PROFILE_NAME="$(plutil -extract Name raw -o - "$PROFILE_PLIST_PATH" 2>/dev/null)"; then
    echo "error: IOS_PROVISIONING_PROFILE_NAME is not set and the provisioning profile has no Name" >&2
    exit 1
  fi
fi
if [[ -z "$PROFILE_NAME" ]]; then
  echo "error: IOS_PROVISIONING_PROFILE_NAME is empty and could not be derived from the provisioning profile" >&2
  exit 1
fi
validate_single_line IOS_PROVISIONING_PROFILE_NAME "$PROFILE_NAME"

PROFILE_INSTALL_DIRS=(
  "$HOME/Library/MobileDevice/Provisioning Profiles"
  "$HOME/Library/Developer/Xcode/UserData/Provisioning Profiles"
)
profile_install_index=0
for PROFILE_INSTALL_DIR in "${PROFILE_INSTALL_DIRS[@]}"; do
  mkdir -p -- "$PROFILE_INSTALL_DIR"
  PROFILE_INSTALL_TARGET="$PROFILE_INSTALL_DIR/$PROFILE_UUID.mobileprovision"
  PROFILE_BACKUP_PATH=""
  PROFILE_EXISTED=0
  if [[ -e "$PROFILE_INSTALL_TARGET" ]]; then
    PROFILE_BACKUP_PATH="$WORK_DIR/existing-$profile_install_index-$PROFILE_UUID.mobileprovision"
    cp -p "$PROFILE_INSTALL_TARGET" "$PROFILE_BACKUP_PATH"
    PROFILE_EXISTED=1
  fi
  cp "$PROFILE_PATH" "$PROFILE_INSTALL_TARGET"
  chmod 600 "$PROFILE_INSTALL_TARGET"
  PROFILE_INSTALLED_PATHS+=("$PROFILE_INSTALL_TARGET")
  PROFILE_BACKUP_PATHS+=("$PROFILE_BACKUP_PATH")
  PROFILE_EXISTED_FLAGS+=("$PROFILE_EXISTED")
  profile_install_index=$((profile_install_index + 1))
done

ORIGINAL_KEYCHAINS_RAW="$(security list-keychains -d user 2>/dev/null || true)"
while IFS= read -r keychain_line; do
  keychain_line="${keychain_line#"${keychain_line%%[![:space:]]*}"}"
  keychain_line="${keychain_line%"${keychain_line##*[![:space:]]}"}"
  keychain_line="${keychain_line%\"}"
  keychain_line="${keychain_line#\"}"
  if [[ -n "$keychain_line" ]]; then
    ORIGINAL_KEYCHAINS+=("$keychain_line")
  fi
done <<< "$ORIGINAL_KEYCHAINS_RAW"

KEYCHAIN_PATH="$WORK_DIR/signing.keychain-db"
KEYCHAIN_PASSWORD="$(uuidgen)"
security create-keychain -p "$KEYCHAIN_PASSWORD" "$KEYCHAIN_PATH"
KEYCHAIN_CREATED=1
security set-keychain-settings -lut 21600 "$KEYCHAIN_PATH"
security unlock-keychain -p "$KEYCHAIN_PASSWORD" "$KEYCHAIN_PATH"
security import "$CERT_P12_PATH" \
  -k "$KEYCHAIN_PATH" \
  -P "$IOS_SIGNING_CERTIFICATE_PASSWORD" \
  -T /usr/bin/codesign \
  -T /usr/bin/security \
  -T /usr/bin/xcodebuild >/dev/null
security set-key-partition-list \
  -S apple-tool:,apple:,codesign: \
  -s \
  -k "$KEYCHAIN_PASSWORD" \
  "$KEYCHAIN_PATH" >/dev/null

if (( ${#ORIGINAL_KEYCHAINS[@]} > 0 )); then
  security list-keychains -d user -s "$KEYCHAIN_PATH" "${ORIGINAL_KEYCHAINS[@]}" >/dev/null
else
  security list-keychains -d user -s "$KEYCHAIN_PATH" >/dev/null
fi
KEYCHAIN_ADDED=1
security unlock-keychain -p "$KEYCHAIN_PASSWORD" "$KEYCHAIN_PATH"

EXPORT_OPTIONS_PLIST="$WORK_DIR/ExportOptions.plist"
IOS_EXPORT_METHOD="$IOS_EXPORT_METHOD" \
IOS_SIGNING_STYLE="$IOS_SIGNING_STYLE" \
APPLE_TEAM_ID="$APPLE_TEAM_ID" \
PROFILE_NAME="$PROFILE_NAME" \
python3 - "$EXPORT_OPTIONS_PLIST" <<'PY'
import os
import plistlib
import sys

options = {
    "method": os.environ["IOS_EXPORT_METHOD"],
    "teamID": os.environ["APPLE_TEAM_ID"],
    "signingStyle": os.environ["IOS_SIGNING_STYLE"],
    "manageAppVersionAndBuildNumber": False,
    "stripSwiftSymbols": True,
}
if os.environ["IOS_SIGNING_STYLE"] == "manual":
    options["provisioningProfiles"] = {
        "dev.usbharu.tolostaff.ToloStaff": os.environ["PROFILE_NAME"],
    }
with open(sys.argv[1], "wb") as output_file:
    plistlib.dump(options, output_file, fmt=plistlib.FMT_XML)
PY

ARCHIVE_PATH="$WORK_DIR/archive/ToloStaff.xcarchive"
EXPORT_PATH="$WORK_DIR/export"
DERIVED_DATA_PATH="$WORK_DIR/DerivedData"
mkdir -p -- "$(dirname -- "$ARCHIVE_PATH")" "$EXPORT_PATH"

cd "$REPO_ROOT"

ARCHIVE_SIGNING_ARGS=(
  "DEVELOPMENT_TEAM=$APPLE_TEAM_ID"
  "CODE_SIGN_STYLE=Manual"
  "CODE_SIGN_IDENTITY=$IOS_CODE_SIGN_IDENTITY"
  "PROVISIONING_PROFILE_SPECIFIER=$PROFILE_NAME"
)
if [[ "$IOS_SIGNING_STYLE" == "automatic" ]]; then
  ARCHIVE_SIGNING_ARGS=(
    "DEVELOPMENT_TEAM=$APPLE_TEAM_ID"
    "CODE_SIGN_STYLE=Automatic"
    "CODE_SIGN_IDENTITY=$IOS_CODE_SIGN_IDENTITY"
  )
fi

security unlock-keychain -p "$KEYCHAIN_PASSWORD" "$KEYCHAIN_PATH"
xcodebuild \
  -project "iosApp/iosApp.xcodeproj" \
  -scheme iosApp \
  -configuration Release \
  -destination 'generic/platform=iOS' \
  -archivePath "$ARCHIVE_PATH" \
  -derivedDataPath "$DERIVED_DATA_PATH" \
  "${ARCHIVE_SIGNING_ARGS[@]}" \
  MARKETING_VERSION="$TOLO_RELEASE_MARKETING_VERSION" \
  CURRENT_PROJECT_VERSION="$TOLO_RELEASE_BUILD_NUMBER" \
  archive

security unlock-keychain -p "$KEYCHAIN_PASSWORD" "$KEYCHAIN_PATH"
xcodebuild \
  -exportArchive \
  -archivePath "$ARCHIVE_PATH" \
  -exportOptionsPlist "$EXPORT_OPTIONS_PLIST" \
  -exportPath "$EXPORT_PATH"

shopt -s nullglob
ipa_files=("$EXPORT_PATH"/*.ipa)
shopt -u nullglob

if (( ${#ipa_files[@]} == 0 )); then
  echo "error: xcodebuild did not produce an IPA in the export directory" >&2
  exit 1
fi
if (( ${#ipa_files[@]} > 1 )); then
  echo "error: xcodebuild produced more than one IPA in the export directory" >&2
  exit 1
fi

if [[ -d "$OUTPUT_IPA" ]]; then
  echo "error: output IPA path is a directory: $OUTPUT_IPA" >&2
  exit 1
fi
mkdir -p -- "$(dirname -- "$OUTPUT_IPA")"
cp -f -- "${ipa_files[0]}" "$OUTPUT_IPA"

SIZE_BYTES="$(stat -f '%z' "$OUTPUT_IPA")"
SIZE_HUMAN="$(du -h "$OUTPUT_IPA" | awk '{print $1}')"
echo "IPA created: $OUTPUT_IPA"
echo "Size: $SIZE_HUMAN ($SIZE_BYTES bytes)"
