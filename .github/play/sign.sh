#!/usr/bin/env bash
set -euo pipefail
umask 077
: "${KEYSTORE_B64:?Missing Play upload keystore}" "${STORE_PASS:?Missing store password}"
: "${KEY_ALIAS:?Missing upload alias}" "${CERT_SHA256:?Missing upload certificate fingerprint}"
export KEY_PASS="${KEY_PASS:-$STORE_PASS}"

keystore=$(mktemp "$RUNNER_TEMP/play.XXXXXXXX")
trap 'rm -f -- "$keystore"' EXIT
printf '%s' "$KEYSTORE_B64" | base64 --decode > "$keystore"
unset KEYSTORE_B64

expected=$(printf '%s' "$CERT_SHA256" | tr -d ': ' | tr 'A-F' 'a-f')
actual=$(keytool -exportcert -keystore "$keystore" -storepass:env STORE_PASS -alias "$KEY_ALIAS" |
    sha256sum | cut -d ' ' -f 1)
if [[ ! "$expected" =~ ^[0-9a-f]{64}$ || "$actual" != "$expected" ]]; then
    echo 'The upload certificate does not match Play Console.' >&2
    exit 1
fi

jarsigner -keystore "$keystore" -storepass:env STORE_PASS -keypass:env KEY_PASS \
    -signedjar play.aab unsigned/app-normal-release.aab "$KEY_ALIAS"
jarsigner -verify -strict -keystore "$keystore" -storepass:env STORE_PASS play.aab "$KEY_ALIAS"
