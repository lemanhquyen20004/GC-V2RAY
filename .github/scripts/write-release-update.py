"""Write the update.json asset for a signed release's APKs."""

import argparse
import json
from pathlib import Path
from urllib.parse import quote


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("repository")
    parser.add_argument("tag")
    parser.add_argument("directory", type=Path)
    parser.add_argument("--notes", type=Path)
    args = parser.parse_args()

    module = dict(line.split("=", 1) for line in Path("module/module.prop").read_text().splitlines() if "=" in line)
    version = module["version"].split(" & ")[0]
    base = f"https://github.com/{args.repository}/releases/download/{quote(args.tag, safe='')}"

    def apk_url(abi):
        files = sorted(args.directory.glob(f"*-{abi}.apk"))
        if len(files) != 1 or not files[0].stat().st_size:
            raise ValueError(f"Expected one nonempty {abi} APK in {args.directory}")
        return f"{base}/{quote(files[0].name, safe='')}"

    update = {
        "version": version,
        "versionCode": int(module["versionCode"]),
        "zipUrl": apk_url("universal"),
        "arch": {"arm64-v8a": apk_url("arm64-v8a")},
        "changelog": f"https://github.com/{args.repository}/releases/tag/{quote(args.tag, safe='')}",
    }
    if args.notes:
        update["notes"] = args.notes.read_text().strip()
    (args.directory / "update.json").write_text(json.dumps(update, ensure_ascii=False, indent=2) + "\n")


if __name__ == "__main__":
    main()
