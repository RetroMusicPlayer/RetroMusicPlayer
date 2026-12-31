"""Submit one approved Android App Bundle to the Google Play production track."""

import hashlib
import json
import os
import sys
from pathlib import Path
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

HOST = "https://androidpublisher.googleapis.com"
EDITS = "/androidpublisher/v3/applications/code.name.monkey.retromusic/edits"


def request(method, path, data=None):
    headers = {"Authorization": "Bearer " + os.environ["PLAY_TOKEN"]}
    if isinstance(data, bytes):
        headers["Content-Type"] = "application/octet-stream"
    elif data is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(data).encode()
    req = Request(HOST + path, data=data, headers=headers, method=method)
    with urlopen(req, timeout=180) as response:
        body = response.read()
        return json.loads(body) if body else None


def publish(version, code, bundle, notes):
    edit = EDITS + "/" + request("POST", EDITS, {})["id"]
    try:
        track = edit + "/tracks/production"
        for release in request("GET", track).get("releases", []):
            if release["status"] != "completed":
                sys.exit("Resolve the existing production draft or staged rollout first.")
            if any(int(old) >= int(code) for old in release["versionCodes"]):
                sys.exit(f"Production already contains version code {code} or newer.")

        uploaded = request("POST", "/upload" + edit + "/bundles?uploadType=media", bundle)
        if str(uploaded["versionCode"]) != code or uploaded["sha256"] != hashlib.sha256(bundle).hexdigest():
            sys.exit("Play returned a different bundle or version code.")

        release = {
            "name": version,
            "versionCodes": [code],
            "status": "completed",
            "releaseNotes": [{"language": "en-US", "text": notes}],
        }
        request("PUT", track, {"track": "production", "releases": [release]})
        request("POST", edit + ":validate")
        # Never cancel a review that's already in progress.
        request("POST", edit + ":commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW")
    except BaseException:
        try:
            request("DELETE", edit)
        except URLError:
            print("Could not discard the edit. Check Play Console before retrying.", file=sys.stderr)
        raise


if __name__ == "__main__":
    code = os.environ["CODE"]
    version = os.environ["VERSION"]
    notes = Path(f"fastlane/metadata/android/en-US/changelogs/{code}.txt").read_text().strip()
    try:
        publish(version, code, Path("play.aab").read_bytes(), notes)
    except HTTPError as error:
        sys.exit(f"Google Play HTTP {error.code}: {error.read().decode(errors='replace')}")
    print(f"Submitted {version} ({code}) to Google Play production.")
