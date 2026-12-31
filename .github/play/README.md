# Sign Retro Music and send a build to internal testers

Both workflows appear under **Actions** after the change lands on the default
branch, `dev`. Only `h4h13` can run the release jobs and approve them.
GitHub may show **Run workflow** to other [writers](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow).
The workflows skip release jobs unless the original actor ID and the user starting
the current attempt both match the owner. PRs only check unsigned builds.
GitHub-hosted runners build, sign and upload the release.

| Workflow | Input | Environment | Result after approval |
| --- | --- | --- | --- |
| [Prepare Android release](../workflows/release.yml) | `v7.0.4` | `github-release` | A private GitHub draft with the Normal and F-Droid APKs and SHA-256 checksums |
| [Google Play internal testing](../workflows/play.yml) | `verify` and `7.0.4` | `play-internal` | Check access and active version codes, then discard the temporary edit |
| [Google Play internal testing](../workflows/play.yml) | `publish` and `7.0.4` | `play-internal` | Sign and upload the Normal AAB to internal testing |

1. Set `versionName` and a fresh `versionCode` in `app/build.gradle.kts`. Include English release notes in
   `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (up to 500 characters).
2. In **Actions**, choose the workflow and select **Run workflow** on `dev`. Enter the version.
   For Play, run `verify` first. It needs the Google connection but skips building, signing and uploading.
   After it passes, run `publish` to send the build to testers. Skip the APK workflow if a draft already exists.
3. Before approving, `h4h13` should check the run summary, commit, workflow changes, CI results and notes.
   Confirm the Play version code is unused and resolve any pending edits in Play Console.
   Choose **Review deployments** and approve the named environment. Each workflow has its own approval.
4. Check **Play Console > Testing > Internal testing** and test the update with a tester account.
   If a run fails during upload, check Play Console before retrying. Promote a tested build from
   Play Console separately when ready. This workflow has no production publishing option.

GitHub APKs and Play installs have separate signing histories. Before making a draft public,
compare its signer to the previous release with `apksigner verify --print-certs`. Android cannot
update the debug-signed GitHub v7.0.3 APK directly to the new v7.0.4 release certificate.
Verify backup and restore before removing an installation. Play users should update via Play.

## One-time configuration

### GitHub

Protect [github-release](https://github.com/RetroMusicPlayer/RetroMusicPlayer/settings/environments/32320100774/edit)
and [play-internal](https://github.com/RetroMusicPlayer/RetroMusicPlayer/settings/environments/32800152088/edit).
Allow only the `dev` branch, require only `h4h13` (user ID `2574895`), disable
administrator bypass and allow self-review so the owner can approve a run they initiated.
Review who can change these settings or publish directly on GitHub or Play.

Keep `APK_KEYSTORE_BASE64` and `APK_STORE_PASSWORD` in `github-release`, with the
lowercase certificate digest in `APK_CERT_SHA256`. This workflow expects the existing
single-key PKCS12 file with a shared store and key password. Keep the following Play
credentials in `play-internal` only.

### Google Cloud

Use a dedicated service account and Workload Identity Federation. In Cloud Shell, set
`PROJECT_ID` to the intended Google Cloud project and run these commands once.
Use a new pool dedicated to this workflow. The provider restricts the GitHub
organization, repository, initiating user, workflow, branch, event and environment.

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
  --attribute-condition="assertion.repository_owner_id == '84670735' && assertion.repository_id == '142573775' && assertion.actor_id == '2574895' && assertion.ref == 'refs/heads/dev' && assertion.workflow_ref == 'RetroMusicPlayer/RetroMusicPlayer/.github/workflows/play.yml@refs/heads/dev' && assertion.event_name == 'workflow_dispatch' && assertion.environment == 'play-internal'"
gcloud iam service-accounts add-iam-policy-binding "$account" --project="$PROJECT_ID" \
  --role=roles/iam.workloadIdentityUser \
  --member="principalSet://iam.googleapis.com/$pool/attribute.repository_id/142573775"
echo "PLAY_SERVICE_ACCOUNT=$account"
echo "PLAY_IDENTITY_PROVIDER=$pool/providers/github"
```

Save both values as **variables** in `play-internal`. No service account
JSON key is needed. See [Google's federation guide](https://cloud.google.com/iam/docs/workload-identity-federation-with-deployment-pipelines).

### Play Console and upload key

1. Under **Users and permissions**, invite `PLAY_SERVICE_ACCOUNT` for
   `code.name.monkey.retromusic` only. Grant **View app information (read-only)**
   and **Release apps to testing tracks**. Leave production permissions disabled.
   See [API setup](https://developers.google.com/android-publisher/getting_started)
   and [Play permissions](https://support.google.com/googleplay/android-developer/answer/9844686).
2. Confirm [Play App Signing](https://developer.android.com/studio/publish/app-signing)
   is enabled. Copy the SHA-256 fingerprint from the **upload key certificate**
   to `PLAY_UPLOAD_CERT_SHA256` under **Environment variables** in `play-internal`.
   Use the existing upload key registered for this app. Check its fingerprint separately
   from the GitHub APK certificate and the Play app signing certificate.
3. In **Settings > Environments > play-internal**, add these **Environment secrets**.
   Keep the original upload key backed up securely. Never put credentials in workflow inputs,
   issues, the repository or build logs.

   | Secret | Value |
   | --- | --- |
   | `PLAY_UPLOAD_KEYSTORE_BASE64` | The JKS or PKCS12 file encoded as Base64 on a trusted device |
   | `PLAY_UPLOAD_KEY_ALIAS` | Upload key alias |
   | `PLAY_UPLOAD_STORE_PASSWORD` | Keystore password |
   | `PLAY_UPLOAD_KEY_PASSWORD` | Key password, optional when it matches the store password |

   An optional one-time alternative for provisioning these secrets is
   `bash .github/play/setup-upload-key.sh` from a trusted checkout with GitHub CLI, jq and JDK 21.
   It verifies the certificate and credentials before sending them to the protected GitHub environment.
   All releases run in GitHub Actions.
