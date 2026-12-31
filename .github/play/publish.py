"""Send one approved Android App Bundle to Google Play internal testers."""

import argparse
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


def internal_track(edit, code):
    # Play's track guide calls internal testing "qa". Use the ID returned by Play.
    tracks = request("GET", edit + "/tracks")["tracks"]
    internal = [track for track in tracks if track["track"] in ("internal", "qa")]
    if len(internal) != 1:
        sys.exit("Cannot identify a single internal testing track. Check Play Console.")
    for track in tracks:
        for release in track.get("releases", []):
            if track is internal[0] and release["status"] != "completed":
                sys.exit("Resolve the existing internal test release first.")
            if any(int(old) >= int(code) for old in release.get("versionCodes", [])):
                sys.exit(f"Play already has version code {code} or newer on {track['track']}.")
    return internal[0]["track"]


def verify_access(code):
    """Inspect the track using a temporary edit. Never upload or commit it."""
    edit = EDITS + "/" + request("POST", EDITS, {})["id"]
    try:
        track = internal_track(edit, code)
    finally:
        request("DELETE", edit)
    print(f"Verified Play access to {track}. No active version code is >= {code}. Nothing uploaded.")


def publish(version, code, bundle, notes):
    edit = EDITS + "/" + request("POST", EDITS, {})["id"]
    try:
        track = internal_track(edit, code)
        uploaded = request("POST", "/upload" + edit + "/bundles?uploadType=media", bundle)
        if str(uploaded["versionCode"]) != code or uploaded["sha256"] != hashlib.sha256(bundle).hexdigest():
            sys.exit("Play returned a different bundle or version code.")

        release = {
            "name": version,
            "versionCodes": [code],
            "status": "completed",
            "releaseNotes": [{"language": "en-US", "text": notes}],
        }
        updated = request("PUT", edit + "/tracks/" + track, {"track": track, "releases": [release]})
        if updated["track"] != track or not any(
            code in item.get("versionCodes", []) and item["status"] == "completed"
            for item in updated.get("releases", [])
        ):
            sys.exit("Play did not confirm the requested internal test release.")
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
    parser = argparse.ArgumentParser()
    parser.add_argument("--verify", action="store_true", help="Check Play access without uploading")
    args = parser.parse_args()
    code = os.environ["CODE"]
    try:
        if args.verify:
            verify_access(code)
            sys.exit(0)
        version = os.environ["VERSION"]
        notes = Path(f"fastlane/metadata/android/en-US/changelogs/{code}.txt").read_text().strip()
        publish(version, code, Path("play.aab").read_bytes(), notes)
    except HTTPError as error:
        sys.exit(f"Google Play HTTP {error.code}: {error.read().decode(errors='replace')}")
    print(f"Submitted {version} ({code}) to Google Play internal testing.")
