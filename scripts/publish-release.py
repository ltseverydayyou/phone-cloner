import base64
import hashlib
import os
import re
from pathlib import Path
from github_release import publish_github

root = Path(__file__).resolve().parents[1]
TAG = os.environ.get("RELEASE_TAG") or os.environ.get("GITHUB_REF_NAME", "")
if not re.fullmatch(r"(?:tv-)?v[0-9]+\.[0-9]+\.[0-9]+", TAG):
    raise SystemExit("Set the release tag to vX.Y.Z (phone) or tv-vX.Y.Z (Android TV)")
TV = TAG.startswith("tv-")
VERSION = TAG[3:] if TV else TAG
asset = root / "releases" / ("VyperiaPhoneCloner-" + ("TV-" if TV else "") + VERSION + ".apk")
checksum = asset.with_suffix(".apk.sha256")
asset.write_bytes(base64.b64decode(asset.with_suffix(".apk.b64").read_bytes()))
if hashlib.sha256(asset.read_bytes()).hexdigest() != checksum.read_text(encoding="utf-8-sig").split()[0]:
    raise SystemExit("Package checksum mismatch")
notes = root / "RELEASE_NOTES.md"
title = "Vyperia Phone Cloner " + ("TV " if TV else "") + VERSION
publish_github("ltseverydayyou/phone-cloner", TAG, title, notes.read_text(encoding="utf-8") if notes.is_file() else title, [asset, checksum], latest=False if TV else None)
