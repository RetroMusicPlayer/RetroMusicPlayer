"""Check the unsigned Normal release against bundletool's base manifest."""

import os
import sys
import xml.etree.ElementTree as ET
from zipfile import ZipFile

bundle, manifest = sys.argv[1:]
android = "{http://schemas.android.com/apk/res/android}"
root = ET.parse(manifest).getroot()
expected = {
    "package": "code.name.monkey.retromusic",
    android + "versionCode": os.environ["CODE"],
    android + "versionName": os.environ["VERSION"],
}
for field, value in expected.items():
    if root.get(field) != value:
        sys.exit(f"Unexpected {field} in Play bundle, expected {value}")

application = root.find("application")
if application is None or application.get(android + "debuggable", "false") != "false":
    sys.exit("Expected a non-debuggable application")

with ZipFile(bundle) as archive:
    for path in archive.namelist():
        if path.upper().startswith("META-INF/") and path.upper().endswith((".SF", ".RSA", ".DSA", ".EC")):
            sys.exit("The Play bundle must be unsigned before approval")
