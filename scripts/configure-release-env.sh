#!/usr/bin/env bash
set -euo pipefail

# Generates local.properties (Android) and iosApp/Configuration/Config.local.xcconfig
# (iOS) from TOLO_* environment variables. Generated files are gitignored and must
# never be committed. No configuration values are printed by this script.

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/.." && pwd)"

LOCAL_PROPERTIES_PATH="$REPO_ROOT/local.properties"
IOS_CONFIG_PATH="$REPO_ROOT/iosApp/Configuration/Config.local.xcconfig"
IOS_CONFIG_DIR="$(dirname -- "$IOS_CONFIG_PATH")"

# Default only when unset; an explicitly empty value is rejected below.
TOLO_ENVIRONMENT_ID="${TOLO_ENVIRONMENT_ID-prod}"
TOLO_STACK_URL="${TOLO_STACK_URL:-}"
TOLO_STACK_GATEWAY_URL="${TOLO_STACK_GATEWAY_URL:-}"
TOLO_STACK_ISSUER_URL="${TOLO_STACK_ISSUER_URL:-}"
TOLO_STACK_RESOURCE_BASE_URL="${TOLO_STACK_RESOURCE_BASE_URL:-}"
TOLO_FIREBASE_PROJECT_ID="${TOLO_FIREBASE_PROJECT_ID:-}"
TOLO_FIREBASE_APP_ID="${TOLO_FIREBASE_APP_ID:-}"
TOLO_FIREBASE_API_KEY="${TOLO_FIREBASE_API_KEY:-}"
TOLO_FIREBASE_SENDER_ID="${TOLO_FIREBASE_SENDER_ID:-}"
TOLO_FIREBASE_USE_EMULATOR="${TOLO_FIREBASE_USE_EMULATOR:-NO}"
TOLO_FIREBASE_EMULATOR_HOST="${TOLO_FIREBASE_EMULATOR_HOST:-}"
TOLO_FIREBASE_FIRESTORE_PORT="${TOLO_FIREBASE_FIRESTORE_PORT:-}"
TOLO_FIREBASE_AUTH_PORT="${TOLO_FIREBASE_AUTH_PORT:-}"

REQUIRED_VARS=(
  TOLO_ENVIRONMENT_ID
  TOLO_STACK_URL
  TOLO_FIREBASE_PROJECT_ID
  TOLO_FIREBASE_APP_ID
  TOLO_FIREBASE_API_KEY
  TOLO_FIREBASE_SENDER_ID
)
MISSING_VARS=()
for var_name in "${REQUIRED_VARS[@]}"; do
  if [[ -z "${!var_name:-}" ]]; then
    MISSING_VARS+=("$var_name")
  fi
done
if (( ${#MISSING_VARS[@]} > 0 )); then
  echo "error: missing required environment variables: ${MISSING_VARS[*]}" >&2
  exit 1
fi

INPUT_VARS=(
  TOLO_ENVIRONMENT_ID
  TOLO_STACK_URL
  TOLO_STACK_GATEWAY_URL
  TOLO_STACK_ISSUER_URL
  TOLO_STACK_RESOURCE_BASE_URL
  TOLO_FIREBASE_PROJECT_ID
  TOLO_FIREBASE_APP_ID
  TOLO_FIREBASE_API_KEY
  TOLO_FIREBASE_SENDER_ID
  TOLO_FIREBASE_USE_EMULATOR
  TOLO_FIREBASE_EMULATOR_HOST
  TOLO_FIREBASE_FIRESTORE_PORT
  TOLO_FIREBASE_AUTH_PORT
)

for var_name in "${INPUT_VARS[@]}"; do
  value="${!var_name}"
  if [[ "$value" == *$'\n'* || "$value" == *$'\r'* ]]; then
    echo "error: $var_name must not contain newline characters" >&2
    exit 1
  fi
done

# Java .properties escaping for values: escape backslashes and special
# characters (:, =, #, !), and escape leading spaces so they are preserved.
escape_properties() {
  local value="$1"
  value="${value//\\/\\\\}"
  value="${value//:/\\:}"
  value="${value//=/\\=}"
  value="${value//#/\\#}"
  value="${value//!/\\!}"
  local out=""
  local i=0
  local length=${#value}
  while (( i < length )) && [[ "${value:$i:1}" == " " ]]; do
    out+='\ '
    i=$((i + 1))
  done
  if (( i > 0 )); then
    value="$out${value:$i}"
  fi
  printf '%s' "$value"
}

# xcconfig uses // for comments. Insert $() between any adjacent slashes so
# runs like https:// or https:/// expand back correctly without emitting //.
escape_xcconfig() {
  local value="$1"
  local out=""
  local prev=""
  local i char
  local length=${#value}
  for (( i = 0; i < length; i++ )); do
    char="${value:$i:1}"
    if [[ "$char" == "/" && "$prev" == "/" ]]; then
      out+='$()'
    fi
    out+="$char"
    prev="$char"
  done
  printf '%s' "$out"
}

SDK_DIR_LINE=""
if [[ -f "$LOCAL_PROPERTIES_PATH" && -r "$LOCAL_PROPERTIES_PATH" ]]; then
  while IFS= read -r existing_line || [[ -n "$existing_line" ]]; do
    existing_line="${existing_line%$'\r'}"
    if [[ "$existing_line" == "sdk.dir="* ]]; then
      SDK_DIR_LINE="$existing_line"
      break
    fi
  done < "$LOCAL_PROPERTIES_PATH"
fi

umask 077
mkdir -p -- "$IOS_CONFIG_DIR"

LOCAL_TMP=""
IOS_TMP=""
cleanup() {
  local status=$?
  if [[ -n "$LOCAL_TMP" ]]; then
    rm -f -- "$LOCAL_TMP" || true
  fi
  if [[ -n "$IOS_TMP" ]]; then
    rm -f -- "$IOS_TMP" || true
  fi
  exit "$status"
}
trap cleanup EXIT

LOCAL_TMP="$(mktemp "$REPO_ROOT/local.properties.tmp.XXXXXX")"
IOS_TMP="$(mktemp "$IOS_CONFIG_DIR/Config.local.xcconfig.tmp.XXXXXX")"

{
  if [[ -n "$SDK_DIR_LINE" ]]; then
    printf '%s\n' "$SDK_DIR_LINE"
  fi
  printf 'tolo.environmentId=%s\n' "$(escape_properties "$TOLO_ENVIRONMENT_ID")"
  printf 'tolo.stack.url=%s\n' "$(escape_properties "$TOLO_STACK_URL")"
  printf 'tolo.stack.gatewayUrl=%s\n' "$(escape_properties "$TOLO_STACK_GATEWAY_URL")"
  printf 'tolo.stack.issuerUrl=%s\n' "$(escape_properties "$TOLO_STACK_ISSUER_URL")"
  printf 'tolo.stack.resourceBaseUrl=%s\n' "$(escape_properties "$TOLO_STACK_RESOURCE_BASE_URL")"
  printf 'tolo.firebase.projectId=%s\n' "$(escape_properties "$TOLO_FIREBASE_PROJECT_ID")"
  printf 'tolo.firebase.appId=%s\n' "$(escape_properties "$TOLO_FIREBASE_APP_ID")"
  printf 'tolo.firebase.apiKey=%s\n' "$(escape_properties "$TOLO_FIREBASE_API_KEY")"
  printf 'tolo.firebase.senderId=%s\n' "$(escape_properties "$TOLO_FIREBASE_SENDER_ID")"
  printf 'tolo.firebase.useEmulator=%s\n' "$(escape_properties "$TOLO_FIREBASE_USE_EMULATOR")"
  printf 'tolo.firebase.emulatorHost=%s\n' "$(escape_properties "$TOLO_FIREBASE_EMULATOR_HOST")"
  printf 'tolo.firebase.firestorePort=%s\n' "$(escape_properties "$TOLO_FIREBASE_FIRESTORE_PORT")"
  printf 'tolo.firebase.authPort=%s\n' "$(escape_properties "$TOLO_FIREBASE_AUTH_PORT")"
} > "$LOCAL_TMP"

{
  printf 'TOLO_ENVIRONMENT_ID=%s\n' "$(escape_xcconfig "$TOLO_ENVIRONMENT_ID")"
  printf 'TOLO_STACK_URL=%s\n' "$(escape_xcconfig "$TOLO_STACK_URL")"
  printf 'TOLO_STACK_GATEWAY_URL=%s\n' "$(escape_xcconfig "$TOLO_STACK_GATEWAY_URL")"
  printf 'TOLO_STACK_ISSUER_URL=%s\n' "$(escape_xcconfig "$TOLO_STACK_ISSUER_URL")"
  printf 'TOLO_STACK_RESOURCE_BASE_URL=%s\n' "$(escape_xcconfig "$TOLO_STACK_RESOURCE_BASE_URL")"
  printf 'TOLO_FIREBASE_PROJECT_ID=%s\n' "$(escape_xcconfig "$TOLO_FIREBASE_PROJECT_ID")"
  printf 'TOLO_FIREBASE_APP_ID=%s\n' "$(escape_xcconfig "$TOLO_FIREBASE_APP_ID")"
  printf 'TOLO_FIREBASE_API_KEY=%s\n' "$(escape_xcconfig "$TOLO_FIREBASE_API_KEY")"
  printf 'TOLO_FIREBASE_SENDER_ID=%s\n' "$(escape_xcconfig "$TOLO_FIREBASE_SENDER_ID")"
  printf 'TOLO_FIREBASE_USE_EMULATOR=%s\n' "$(escape_xcconfig "$TOLO_FIREBASE_USE_EMULATOR")"
  printf 'TOLO_FIREBASE_EMULATOR_HOST=%s\n' "$(escape_xcconfig "$TOLO_FIREBASE_EMULATOR_HOST")"
  printf 'TOLO_FIREBASE_FIRESTORE_PORT=%s\n' "$(escape_xcconfig "$TOLO_FIREBASE_FIRESTORE_PORT")"
  printf 'TOLO_FIREBASE_AUTH_PORT=%s\n' "$(escape_xcconfig "$TOLO_FIREBASE_AUTH_PORT")"
} > "$IOS_TMP"

mv -f -- "$LOCAL_TMP" "$LOCAL_PROPERTIES_PATH"
LOCAL_TMP=""
mv -f -- "$IOS_TMP" "$IOS_CONFIG_PATH"
IOS_TMP=""

echo "Wrote local.properties and iosApp/Configuration/Config.local.xcconfig"
