"""Build metadata and Git publication for the signed GC V2Ray Dev channel."""

import argparse
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from urllib.request import urlopen
from zipfile import ZipFile

REPOSITORY = "lemanhquyen20004/GC-V2RAY"
REMOTE = f"https://github.com/{REPOSITORY}.git"
RAW = f"https://raw.githubusercontent.com/{REPOSITORY}"
REF = "refs/heads/dev-build"
DEV_VERSION = "vdev"
DEV_MANIFEST = "vdev.json"
LEGACY_MANIFEST = "update.json"
PACKAGE = "com.gacon.gcv2ray"
# Public certificate fingerprint from the v1.6 APK installed by Dev testers.
SIGNER = "a376f35d2b8a9b0e0854fe12e44e6fdb8873714ddc9be532e61334bd0b456bf1"
ABIS = ("arm64-v8a", "universal")
ROOT = Path(__file__).resolve().parents[2]


def run(*args, cwd=ROOT):
    return subprocess.run(args, cwd=cwd, text=True, check=True, stdout=subprocess.PIPE).stdout.strip()


def properties(text):
    return dict(line.split("=", 1) for line in text.splitlines() if "=" in line)


def channel_head():
    return run("git", "ls-remote", REMOTE, REF).split("\t", 1)[0]


def next_code(head):
    base = int(properties((ROOT / "module/module.prop").read_text())["versionCode"])
    if not head:
        return base + 1
    with urlopen(f"{RAW}/{head}/{LEGACY_MANIFEST}", timeout=30) as response:
        current = json.load(response)
    return max(base, int(current["versionCode"])) + 1


def verify_apk(apk, abi, version, code, build_tools):
    signer = run(str(build_tools / "apksigner"), "verify", "--print-certs", str(apk))
    fingerprints = re.findall(r"certificate SHA-256 digest: ([0-9a-f]+)", signer)
    if fingerprints != [SIGNER]:
        raise ValueError(f"{apk.name}: signing certificate differs from the v1.6 APK")

    details = run(str(build_tools / "aapt"), "dump", "badging", str(apk))
    expected = f"package: name='{PACKAGE}' versionCode='{code}' versionName='{version}'"
    if not details.startswith(expected):
        raise ValueError(f"{apk.name}: expected {PACKAGE} {version} ({code})")

    with ZipFile(apk) as archive:
        abis = {name.split("/")[1] for name in archive.namelist() if name.endswith("/libxray.so")}
        expected_abis = {abi} if abi != "universal" else {
            "arm64-v8a", "armeabi-v7a", "x86_64", "x86",
        }
        if abis != expected_abis:
            raise ValueError(f"{apk.name}: expected native binaries for {sorted(expected_abis)}")
        module = properties(archive.read("module.prop").decode())
    if (module["version"], module["versionCode"], module["updateJson"]) != (
        version, str(code), f"{RAW}/{REF}/{DEV_MANIFEST}",
    ):
        raise ValueError(f"{apk.name}: module and Dev APK metadata disagree")


def publish(arm64, universal, notes):
    base = properties((ROOT / "module/module.prop").read_text())["version"].split(" & ")[0]
    head = channel_head()
    code = next_code(head)
    version = DEV_VERSION
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ["ANDROID_SDK_ROOT"])
    build_tools = sdk / "build-tools/35.0.0"
    packages = dict(zip(ABIS, (arm64, universal)))
    for abi, apk in packages.items():
        verify_apk(apk, abi, version, code, build_tools)

    source = run("git", "rev-parse", "HEAD")
    if os.environ.get("GITHUB_ACTIONS") == "true":
        dev = run("git", "ls-remote", REMOTE, "refs/heads/dev").split("\t", 1)[0]
        if source != dev:
            raise ValueError("This run is no longer the head of the dev source branch")

    with tempfile.TemporaryDirectory(prefix="gc-v2ray-dev-") as tmp:
        folder = Path(tmp)

        def git(*args):
            return run("git", *args, cwd=folder)

        git("init", "-q")
        git("config", "user.name", "GC V2Ray Dev")
        git("config", "user.email", "gc-v2ray-dev@users.noreply.github.com")
        if head:
            git("fetch", "-q", "--depth=1", REMOTE, REF)
            git("checkout", "-q", "--detach", head)
            for old in folder.glob("GC-V2Ray-*.apk"):
                old.unlink()

        names = {}
        for abi, apk in packages.items():
            names[abi] = f"GC-V2Ray-{version}-{abi}.apk"
            shutil.copyfile(apk, folder / names[abi])
        git("add", "-A")
        git("commit", "-qm", f"Add signed {version} APKs (build {code})")
        payload = git("rev-parse", "HEAD")
        urls = {abi: f"{RAW}/{payload}/{name}" for abi, name in names.items()}
        update = {
            "version": version,
            "versionCode": code,
            "zipUrl": urls["universal"],
            "arch": {"arm64-v8a": urls["arm64-v8a"]},
            "notes": notes.strip(),
            "sourceCommit": source,
        }
        (folder / DEV_MANIFEST).write_text(json.dumps(update, ensure_ascii=False, indent=2) + "\n")
        # The first Dev app recognizes the old version pattern and verifies the APK by code.
        legacy = {**update, "version": f"{base}-dev.{code}"}
        (folder / LEGACY_MANIFEST).write_text(json.dumps(legacy, ensure_ascii=False, indent=2) + "\n")
        git("add", DEV_MANIFEST, LEGACY_MANIFEST)
        git("commit", "-qm", f"Publish {version} build {code} to the Dev update channel")
        git("push", REMOTE, f"HEAD:{REF}")
        print(json.dumps(update, ensure_ascii=False, indent=2))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("next-code")
    release = commands.add_parser("publish")
    release.add_argument("--arm64", required=True, type=Path)
    release.add_argument("--universal", required=True, type=Path)
    release.add_argument("--notes", required=True)
    args = parser.parse_args()
    if args.command == "next-code":
        print(next_code(channel_head()))
    else:
        publish(args.arm64, args.universal, args.notes)


if __name__ == "__main__":
    main()
