"""Recover the pinned ARM64 runtime from a local PocketQuota release APK."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import tempfile
import zipfile

root = Path(__file__).resolve().parents[1]
pin = json.loads((root / "prebuilt/runtime.json").read_text(encoding="utf-8"))
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("apk", type=Path)
args = parser.parse_args()
destination = root / "prebuilt" / pin["directory"] / pin["library"]


def check(path):
    with path.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != pin["sha256"]:
            raise SystemExit(f"Runtime SHA-256 mismatch: {path.name}")


if destination.exists():
    check(destination)
    print("Verified existing runtime:", destination)
else:
    destination.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=destination.parent) as folder:
        candidate = Path(folder) / destination.name
        with zipfile.ZipFile(args.apk) as apk:
            entry = apk.getinfo("lib/" + pin["library"])
            if entry.file_size > 128 * 1024 * 1024:
                raise SystemExit("Unexpected runtime size")
            with apk.open(entry) as source, candidate.open("xb") as output:
                shutil.copyfileobj(source, output)
        check(candidate)
        with candidate.open("rb") as source, destination.open("xb") as output:
            try:
                shutil.copyfileobj(source, output)
                output.flush()
            except OSError:
                output.close()
                destination.unlink()
                raise
    print("Restored and verified:", destination)
