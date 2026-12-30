"""Publish exactly one APK, without touching drafts or non-APK assets."""

import hashlib
import json
import os
from pathlib import Path
import subprocess


def gh(*args):
    return subprocess.check_output(["gh", *args], text=True)


def pages(path):
    data = gh("api", "--paginate", "--slurp", f"repos/{{owner}}/{{repo}}/{path}?per_page=100")
    return [item for page in json.loads(data) for item in page]


def published():
    releases = [r for r in pages("releases") if not r["draft"] and r["published_at"]]
    return sorted(releases, key=lambda r: (r["published_at"], r["id"]), reverse=True)


def apks(release):
    # The embedded asset list on a release can be incomplete.
    return [a for a in pages(f"releases/{release['id']}/assets")
            if a["name"].lower().endswith(".apk")]


def publish(release_id, apk):
    releases = published()
    if not releases or releases[0]["id"] != release_id:
        print("Skipping a release that is no longer newest.")
        return

    if releases[0].get("immutable"):
        raise RuntimeError("The target release is immutable")

    size = apk.stat().st_size
    if not size:
        raise ValueError("Empty APK")
    digest = "sha256:" + hashlib.sha256(apk.read_bytes()).hexdigest()

    def matches(asset):
        return (asset["name"] == apk.name and asset["state"] == "uploaded"
                and asset["size"] == size and asset["digest"] == digest)

    # Collect every page before deleting anything, so offsets cannot shift.
    remove = []
    already_uploaded = False
    for release in releases:
        for asset in apks(release):
            if release["id"] == release_id and matches(asset):
                already_uploaded = True
            else:
                if release.get("immutable"):
                    raise RuntimeError(f"Cannot remove APK from immutable release {release['tag_name']}")
                remove.append(asset["id"])

    if published()[0]["id"] != release_id:
        print("A newer release appeared during the inventory. Skipping.")
        return
    for asset_id in remove:
        print(f"Removing APK asset {asset_id}")
        gh("api", "--method", "DELETE", f"repos/{{owner}}/{{repo}}/releases/assets/{asset_id}")
    if not already_uploaded:
        gh("release", "upload", "--", releases[0]["tag_name"], str(apk))

    uploaded = apks(releases[0])
    if len(uploaded) != 1 or not matches(uploaded[0]):
        raise RuntimeError("Uploaded APK failed verification")
    print(f"Verified {apk.name} on {releases[0]['tag_name']}")


if __name__ == "__main__":
    publish(int(os.environ["RELEASE_ID"]), Path("app-release.apk"))
