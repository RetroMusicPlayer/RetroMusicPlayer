"""Exercise internal testing offline, including failure cleanup."""

import hashlib
import unittest
from unittest.mock import patch

import publish


class PlayEditTest(unittest.TestCase):
    def setUp(self):
        self.track = {"track": "internal", "releases": [{"status": "completed", "versionCodes": ["10703"]}]}
        self.tracks = {"tracks": [self.track, {"track": "production"}]}
        self.bundle = b"test bundle"
        self.upload = {"versionCode": 10704, "sha256": hashlib.sha256(self.bundle).hexdigest()}
        self.updated = {"track": "internal", "releases": [{"status": "completed", "versionCodes": ["10704"]}]}
        self.responses = [{"id": "123"}, self.tracks, self.upload, self.updated, {}, {}]
        self.edit = publish.EDITS + "/123"

    def submit(self):
        publish.publish("7.0.4", "10704", self.bundle, "Notes")

    def test_access_check_never_uploads_or_commits(self):
        with patch.object(publish, "request", side_effect=self.responses) as api:
            publish.verify_access("10704")
        self.assertEqual([call.args for call in api.call_args_list], [
            ("POST", publish.EDITS, {}),
            ("GET", self.edit + "/tracks"),
            ("DELETE", self.edit),
        ])

    def test_access_check_discards_edit_on_failure(self):
        self.responses[1] = PermissionError()
        with patch.object(publish, "request", side_effect=self.responses) as api:
            with self.assertRaises(PermissionError):
                publish.verify_access("10704")
            api.assert_called_with("DELETE", self.edit)

    def test_internal_release_after_validation(self):
        with patch.object(publish, "request", side_effect=self.responses) as api:
            self.submit()
        calls = [call.args for call in api.call_args_list]
        self.assertEqual(calls[1], ("GET", self.edit + "/tracks"))
        self.assertEqual(calls[2], ("POST", "/upload" + self.edit + "/bundles?uploadType=media", self.bundle))
        self.assertEqual(calls[3][:2], ("PUT", self.edit + "/tracks/internal"))
        self.assertEqual(calls[3][2]["track"], "internal")
        self.assertEqual(calls[3][2]["releases"], [{
            "name": "7.0.4", "versionCodes": ["10704"], "status": "completed",
            "releaseNotes": [{"language": "en-US", "text": "Notes"}],
        }])
        self.assertEqual(calls[4:], [
            ("POST", self.edit + ":validate"),
            ("POST", self.edit + ":commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW"),
        ])

    def test_qa_track_id(self):
        self.track["track"] = self.updated["track"] = "qa"
        with patch.object(publish, "request", side_effect=self.responses) as api:
            self.submit()
        self.assertEqual(api.call_args_list[3].args[1], self.edit + "/tracks/qa")

    def test_missing_or_ambiguous_track_or_reused_code_blocks_upload(self):
        for tracks in [[], [{"track": "production"}], [self.track, {"track": "qa"}],
                       [self.track, {"track": "beta", "releases": [{"versionCodes": ["10704"]}]}]]:
            self.tracks["tracks"] = tracks
            with self.subTest(tracks=tracks), patch.object(publish, "request", side_effect=self.responses) as api:
                with self.assertRaises(SystemExit):
                    self.submit()
                self.assertEqual(api.call_count, 3)
                api.assert_called_with("DELETE", self.edit)

    def test_wrong_track_or_unconfirmed_code_blocks_commit(self):
        for response in [{"track": "production"}, {"track": "internal", "releases": []}]:
            self.responses[3] = response
            with self.subTest(response=response), patch.object(publish, "request", side_effect=self.responses) as api:
                with self.assertRaises(SystemExit):
                    self.submit()
                api.assert_called_with("DELETE", self.edit)
                self.assertFalse(any(":commit" in call.args[1] for call in api.call_args_list))

    def test_conflict_blocks_upload(self):
        for status, code in [("draft", "10703"), ("inProgress", "10703"), ("halted", "10703"),
                             ("completed", "10704"), ("completed", "10705")]:
            self.track["releases"] = [{"status": status, "versionCodes": [code]}]
            with self.subTest(status=status, code=code), patch.object(publish, "request", side_effect=self.responses) as api:
                with self.assertRaises(SystemExit):
                    self.submit()
                self.assertEqual(api.call_count, 3)
                api.assert_called_with("DELETE", self.edit)

    def test_unexpected_upload_or_failed_validation_blocks_commit(self):
        for response in [{"versionCode": 10705}, {"sha256": "wrong"}, {}]:
            self.responses[2] = {**self.upload, **response}
            self.responses[4] = ValueError("validation failed")
            with self.subTest(response=response), patch.object(publish, "request", side_effect=self.responses) as api:
                with self.assertRaises((SystemExit, ValueError)):
                    self.submit()
                api.assert_called_with("DELETE", self.edit)
                self.assertFalse(any(":commit" in call.args[1] for call in api.call_args_list))


if __name__ == "__main__":
    unittest.main()
