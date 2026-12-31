"""Exercise the production edit offline, including failure cleanup."""

import hashlib
import unittest
from unittest.mock import patch

import publish


class PlayEditTest(unittest.TestCase):
    def setUp(self):
        self.track = {"releases": [{"status": "completed", "versionCodes": ["10703"]}]}
        self.bundle = b"test bundle"
        self.upload = {"versionCode": 10704, "sha256": hashlib.sha256(self.bundle).hexdigest()}
        self.responses = [{"id": "123"}, self.track, self.upload, {}, {}, {}]
        self.edit = publish.EDITS + "/123"

    def submit(self):
        publish.publish("7.0.4", "10704", self.bundle, "Notes")

    def test_full_release_after_validation(self):
        with patch.object(publish, "request", side_effect=self.responses) as api:
            self.submit()
        calls = [call.args for call in api.call_args_list]
        self.assertEqual(calls[1], ("GET", self.edit + "/tracks/production"))
        self.assertEqual(calls[2], ("POST", "/upload" + self.edit + "/bundles?uploadType=media", self.bundle))
        self.assertEqual(calls[3][:2], ("PUT", self.edit + "/tracks/production"))
        self.assertEqual(calls[3][2]["releases"], [{
            "name": "7.0.4", "versionCodes": ["10704"], "status": "completed",
            "releaseNotes": [{"language": "en-US", "text": "Notes"}],
        }])
        self.assertEqual(calls[4:], [
            ("POST", self.edit + ":validate"),
            ("POST", self.edit + ":commit?changesInReviewBehavior=ERROR_IF_IN_REVIEW"),
        ])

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
