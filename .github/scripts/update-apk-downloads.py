import json
import os
import re
import subprocess
from dataclasses import dataclass
from pathlib import Path
from urllib.parse import quote


ABIS = {"arm64-v8a": "ARM64", "universal": "Universal"}
RELEASE_TAG = re.compile(r"(?:gc-v2ray-)?(v\d+\.\d+(?:\.\d+)?(?:[-+][A-Za-z0-9.-]+)?)")
TEST_BRANCH = re.compile(r"gc-v2ray-(v\d+\.\d+(?:\.\d+)?)-test-apk")
START = "<!-- latest-apk:start -->"
END = "<!-- latest-apk:end -->"


@dataclass
class Download:
    version: str
    page: str
    links: dict[str, str]
    source: str


def version_number(label):
    numbers = re.match(r"v(\d+)\.(\d+)(?:\.(\d+))?", label)
    return tuple(int(number or 0) for number in numbers.groups())


def github(path, *, pages=False):
    args = ["gh", "api", path]
    if pages:
        args += ["--paginate", "--jq", ".[]"]
        return [json.loads(line) for line in subprocess.check_output(args, text=True).splitlines() if line]
    return json.loads(subprocess.check_output(args, text=True))


def latest_download(repo):
    public_releases = github(f"repos/{repo}/releases?per_page=100", pages=True)
    best_release = None
    best_rank = None
    for release in public_releases:
        tag = RELEASE_TAG.fullmatch(release["tag_name"])
        if not tag or release["draft"]:
            continue
        links = {}
        for asset in release["assets"]:
            if asset["state"] != "uploaded" or asset["size"] <= 0:
                continue
            for abi in ABIS:
                if asset["name"].lower().endswith(f"-{abi}.apk"):
                    links[abi] = (
                        f"https://github.com/{repo}/releases/download/"
                        f"{quote(release['tag_name'], safe='')}/{quote(asset['name'], safe='')}"
                    )
        if not links:
            continue
        rank = (version_number(tag[1]), not release["prerelease"], release["published_at"] or "")
        if best_rank is None or rank > best_rank:
            best_rank = rank
            best_release = Download(tag[1], release["html_url"], links, "GitHub Releases")

    builds = github(f"repos/{repo}/branches?per_page=100", pages=True)
    test_builds = [
        (tag[1], branch) for branch in builds if (tag := TEST_BRANCH.fullmatch(branch["name"]))
    ]
    for version, branch in sorted(test_builds, key=lambda build: version_number(build[0]), reverse=True):
        if best_release and version_number(version) <= version_number(best_release.version):
            break
        sha = branch["commit"]["sha"]
        files = github(f"repos/{repo}/git/trees/{sha}")["tree"]
        entries = {entry["path"] for entry in files if entry["type"] == "blob" and entry["size"] > 0}
        links = {}
        for abi in ABIS:
            name = f"GC-V2Ray-{version}-{abi}.apk"
            if name in entries:
                links[abi] = f"https://raw.githubusercontent.com/{repo}/{sha}/{name}"
        if links:
            page = f"https://github.com/{repo}/tree/{branch['name']}"
            return Download(version, page, links, "nhánh tải thử")
    return best_release


def download_section(repo, download):
    releases = f"https://github.com/{repo}/releases"
    if download is None:
        return f"[Xem các bản phát hành]({releases})"
    links = " · ".join(
        f"[**Tải APK {label}**]({download.links[abi]})" for abi, label in ABIS.items() if abi in download.links
    )
    return (
        f"**Bản APK mới nhất · {download.version}** từ {download.source}.\n\n"
        f"{links}\n\n"
        f"[Xem bản này]({download.page}) · [Các bản phát hành]({releases})"
    )


def main():
    repo = os.environ.get("GITHUB_REPOSITORY", "lemanhquyen20004/GC-V2RAY")
    readme = Path("README.md")
    text = readme.read_text(encoding="utf-8")
    if text.count(START) != 1 or text.count(END) != 1 or text.index(START) > text.index(END):
        raise ValueError("The README APK markers are missing or out of order")
    intro, rest = text.split(START, 1)
    _, after = rest.split(END, 1)
    section = download_section(repo, latest_download(repo))
    updated = f"{intro}{START}\n{section}\n{END}{after}"
    if updated != text:
        readme.write_text(updated, encoding="utf-8")


if __name__ == "__main__":
    main()
