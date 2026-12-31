# Release Retro Music to Google Play

[Google Play release](../workflows/play.yml) runs when a push to `dev` raises
`versionCode` in `app/build.gradle.kts`. Pull requests only check the release.
For a missed release, use **Actions → Google Play release → Run workflow** on
`dev` and enter the version without a prefix, for example `7.0.4` (`10704`).
The workflow is available for manual runs once merged into `dev`.
It runs independently of the GitHub APK draft and F-Droid.

1. Include English release notes in `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (up to 500 characters).
2. Check the run summary, commit, version, notes and CI results. In Play Console, confirm
   the code is unused across tracks and check for pending changes or a staged rollout.
3. Only `h4h13` can approve **Review deployments → play-production**. Approval lets
   the workflow sign the verified Normal bundle and request **full production rollout**.
   Google still reviews the change. If managed publishing is enabled, publish approved
   changes from Play Console. Check the production track before retrying a failed run.

## One-time configuration

### GitHub

In [play-production](https://github.com/RetroMusicPlayer/RetroMusicPlayer/settings/environments/32799629173/edit),
allow only the `dev` branch, require only `h4h13` (user ID `2574895`), disable
administrator bypass and allow self-review so the owner can approve a run they initiated.
Keep all Play secrets and variables in this environment. The workflow checks GitHub's
recorded reviewer before signing. These rules govern CI. Audit direct Play Console
access separately.

### Google Cloud

Use a dedicated service account and Workload Identity Federation. In Cloud Shell, set
`PROJECT_ID` to the intended Google Cloud project and run these commands once.
Use a new pool dedicated to this workflow. The provider restricts the GitHub
organization, repository, workflow, branch, event and environment.

```bash
set -eu
: "${PROJECT_ID:?Set PROJECT_ID first}"
number=$(gcloud projects describe "$PROJECT_ID" --format='value(projectNumber)')
account="retro-play@$PROJECT_ID.iam.gserviceaccount.com"
pool="projects/$number/locations/global/workloadIdentityPools/retro-play"
gcloud services enable androidpublisher.googleapis.com iam.googleapis.com \
  iamcredentials.googleapis.com sts.googleapis.com --project="$PROJECT_ID"
gcloud iam service-accounts create retro-play --project="$PROJECT_ID"
gcloud iam workload-identity-pools create retro-play --location=global --project="$PROJECT_ID"
gcloud iam workload-identity-pools providers create-oidc github \
  --project="$PROJECT_ID" --location=global --workload-identity-pool=retro-play \
  --issuer-uri=https://token.actions.githubusercontent.com \
  --attribute-mapping="google.subject=assertion.sub,attribute.repository_id=assertion.repository_id" \
  --attribute-condition="assertion.repository_owner_id == '84670735' && assertion.repository_id == '142573775' && assertion.ref == 'refs/heads/dev' && assertion.workflow_ref == 'RetroMusicPlayer/RetroMusicPlayer/.github/workflows/play.yml@refs/heads/dev' && assertion.event_name in ['push', 'workflow_dispatch'] && assertion.environment == 'play-production'"
gcloud iam service-accounts add-iam-policy-binding "$account" --project="$PROJECT_ID" \
  --role=roles/iam.workloadIdentityUser \
  --member="principalSet://iam.googleapis.com/$pool/attribute.repository_id/142573775"
echo "PLAY_SERVICE_ACCOUNT=$account"
echo "PLAY_IDENTITY_PROVIDER=$pool/providers/github"
```

Save both output values as GitHub environment **variables**. No service account
JSON key is needed. See [Google's federation guide](https://cloud.google.com/iam/docs/workload-identity-federation-with-deployment-pipelines).

### Play Console and upload key

1. Under **Users and permissions**, invite `PLAY_SERVICE_ACCOUNT` for
   `code.name.monkey.retromusic` only. Grant **View app information (read-only)**
   and **Release to production, exclude devices, and use Play App Signing**.
   See [API setup](https://developers.google.com/android-publisher/getting_started)
   and [Play permissions](https://support.google.com/googleplay/android-developer/answer/9844686).
2. Confirm [Play App Signing](https://developer.android.com/studio/publish/app-signing)
   is enabled. Copy the SHA-256 fingerprint from the **upload key certificate**
   to environment variable `PLAY_UPLOAD_CERT_SHA256`. Use the corresponding
   existing upload keystore. The GitHub APK signing key and Play app signing
   certificate serve different purposes.
3. From a trusted local terminal, set `UPLOAD_KEYSTORE` to the JKS or PKCS12
   file path and run the following. GitHub CLI prompts privately for the other
   environment **secrets**. Omit the last command if both passwords match.

```bash
set -eo pipefail
: "${UPLOAD_KEYSTORE:?Set the local upload keystore path first}"
play_secret() {
  gh secret set "$1" --repo RetroMusicPlayer/RetroMusicPlayer --env play-production
}
base64 < "$UPLOAD_KEYSTORE" | tr -d '\n' | play_secret PLAY_UPLOAD_KEYSTORE_BASE64
play_secret PLAY_UPLOAD_KEY_ALIAS
play_secret PLAY_UPLOAD_STORE_PASSWORD
play_secret PLAY_UPLOAD_KEY_PASSWORD
```
