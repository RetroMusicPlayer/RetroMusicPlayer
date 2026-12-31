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

read -r -p 'Absolute path to the existing Play upload keystore: ' keystore
[[ -f "$keystore" && -r "$keystore" ]] || { echo 'Cannot read that file.' >&2; exit 1; }
read -r -p 'Play Console upload key certificate SHA-256: ' expected
expected=$(printf '%s' "$expected" | tr -d ': ' | tr 'A-F' 'a-f')
[[ "$expected" =~ ^[0-9a-f]{64}$ ]] || { echo 'Invalid SHA-256 fingerprint.' >&2; exit 1; }
read -r -p 'Key alias: ' alias
IFS= read -r -s -p 'Keystore password: ' store_pass
printf '\n'
IFS= read -r -s -p 'Key password (press Return if the same): ' key_pass
printf '\n'
key_pass=${key_pass:-$store_pass}
actual=$(STORE_PASS="$store_pass" keytool -exportcert -keystore "$keystore" \
    -storepass:env STORE_PASS -alias "$alias" | shasum -a 256 | cut -d ' ' -f 1)
[[ "$expected" == "$actual" ]] || { echo 'Wrong upload certificate. Nothing sent.' >&2; exit 1; }
# Check private key access locally without writing a signed app or exporting the key.
STORE_PASS="$store_pass" KEY_PASS="$key_pass" keytool -certreq -alias "$alias" \
    -keystore "$keystore" -storepass:env STORE_PASS -keypass:env KEY_PASS >/dev/null

read -r -p "Set the Play upload secrets in $repo / $environment? [y/N] " answer
[[ "$answer" == y || "$answer" == Y ]] || exit 1
play_secret() {
    gh secret set "$1" --repo "$repo" --env "$environment"
}
base64 < "$keystore" | tr -d '\n' | play_secret PLAY_UPLOAD_KEYSTORE_BASE64
printf '%s' "$alias" | play_secret PLAY_UPLOAD_KEY_ALIAS
printf '%s' "$store_pass" | play_secret PLAY_UPLOAD_STORE_PASSWORD
printf '%s' "$key_pass" | play_secret PLAY_UPLOAD_KEY_PASSWORD
gh variable set PLAY_UPLOAD_CERT_SHA256 --repo "$repo" --env "$environment" --body "$actual"
echo 'Upload key configured for Google Play internal testing.'
