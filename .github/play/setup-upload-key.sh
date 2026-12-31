#!/usr/bin/env bash
# Run locally from a trusted checkout. Send credentials only to the protected environment.
set +x
set -euo pipefail
umask 077
export GH_HOST=github.com
repo=RetroMusicPlayer/RetroMusicPlayer
environment=play-internal
endpoint="repos/$repo/environments/$environment"
if [[ ! -t 0 || -n "${GITHUB_ACTIONS:-}" ]]; then
    echo "Run this from an interactive terminal on your own computer." >&2
    exit 1
fi
if [[ "$(uname)" == Darwin && ! -x "${JAVA_HOME:-}/bin/keytool" ]]; then
    export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
    export PATH="$JAVA_HOME/bin:$PATH"
fi

gh api "$endpoint" | jq -e '
    .can_admins_bypass == false and .deployment_branch_policy.custom_branch_policies and
    ([.protection_rules[] | select(.type == "required_reviewers") | .reviewers[].reviewer.id] == [2574895])
' >/dev/null || { echo "Check the owner approval rules first." >&2; exit 1; }
gh api "$endpoint/deployment-branch-policies" | jq -e '
    .total_count == 1 and .branch_policies[0].name == "dev" and .branch_policies[0].type == "branch"
' >/dev/null || { echo "Restrict the environment to dev first." >&2; exit 1; }

expected=$(gh variable get PLAY_UPLOAD_CERT_SHA256 --repo "$repo" --env "$environment")
expected=$(printf '%s' "$expected" | tr -d ': ' | tr 'A-F' 'a-f')
[[ "$expected" =~ ^[0-9a-f]{64}$ ]] || { echo 'Set PLAY_UPLOAD_CERT_SHA256 from Play Console first.' >&2; exit 1; }

if [[ "$OSTYPE" == darwin* && "${1:-}" == --choose-file ]]; then
    keystore=$(osascript -e 'POSIX path of (choose file with prompt "Select Retro Music’s existing Google Play upload keystore")')
else
    read -r -p 'Absolute path to the existing Play upload keystore: ' keystore
fi
[[ -f "$keystore" && -r "$keystore" ]] || { echo 'Cannot read that file.' >&2; exit 1; }
IFS= read -r -s -p 'Keystore password: ' store_pass
printf '\n'
aliases=$(STORE_PASS="$store_pass" keytool -J-Duser.language=en -list -v -keystore "$keystore" \
    -storepass:env STORE_PASS | sed -n 's/^Alias name: //p')
if [[ -n "$aliases" && "$aliases" != *$'\n'* ]]; then
    alias="$aliases"
else
    printf 'Available aliases:\n%s\n' "$aliases"
    read -r -p 'Play upload alias: ' alias
fi
actual=$(STORE_PASS="$store_pass" keytool -exportcert -keystore "$keystore" \
    -storepass:env STORE_PASS -alias "$alias" | shasum -a 256 | cut -d ' ' -f 1)
[[ "$expected" == "$actual" ]] || { echo 'Wrong upload certificate. Nothing sent.' >&2; exit 1; }
echo 'Certificate matches the Play upload fingerprint configured in GitHub.'
IFS= read -r -s -p 'Key password (press Return if the same): ' key_pass
printf '\n'
key_pass=${key_pass:-$store_pass}

# Export only the matching key, wrapped with a new random password for CI.
work=$(mktemp -d)
trap 'rm -f -- "$work/upload.p12"; rmdir "$work"' EXIT
ci_pass=$(openssl rand -hex 32)
STORE_PASS="$store_pass" KEY_PASS="$key_pass" CI_PASS="$ci_pass" keytool -importkeystore \
    -srckeystore "$keystore" -srcstorepass:env STORE_PASS -srckeypass:env KEY_PASS -srcalias "$alias" \
    -destkeystore "$work/upload.p12" -deststoretype PKCS12 -destalias upload \
    -deststorepass:env CI_PASS -destkeypass:env CI_PASS -noprompt
unset store_pass key_pass
CI_PASS="$ci_pass" keytool -certreq -alias upload -keystore "$work/upload.p12" -storepass:env CI_PASS >/dev/null
copy_cert=$(CI_PASS="$ci_pass" keytool -exportcert -keystore "$work/upload.p12" \
    -storepass:env CI_PASS -alias upload | shasum -a 256 | cut -d ' ' -f 1)
[[ "$copy_cert" == "$expected" ]] || { echo 'Copied certificate mismatch. Nothing sent.' >&2; exit 1; }

echo 'Approved GitHub Actions jobs will have access to a copy of this private key.'
echo 'Your original passwords, keystore file and any other aliases stay on this device.'
read -r -p "Set the upload secrets in $repo / $environment? [y/N] " answer
[[ "$answer" == y || "$answer" == Y ]] || exit 1
play_secret() {
    gh secret set "$1" --repo "$repo" --env "$environment"
}
printf '%s' upload | play_secret PLAY_UPLOAD_KEY_ALIAS
printf '%s' "$ci_pass" | play_secret PLAY_UPLOAD_STORE_PASSWORD
printf '%s' "$ci_pass" | play_secret PLAY_UPLOAD_KEY_PASSWORD
base64 < "$work/upload.p12" | tr -d '\n' | play_secret PLAY_UPLOAD_KEYSTORE_BASE64
echo 'Upload key configured for Google Play internal testing.'
