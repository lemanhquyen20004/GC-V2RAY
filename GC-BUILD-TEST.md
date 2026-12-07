# GC V2Ray v1.3 test source

This is the renamed Android source with the approved Neon Lime UI, Root/Non-Root mode label and elapsed connection display. The original mode selection and engine entry points are preserved; the circular power button calls the original toggleService. The timer starts on the first successful engine status observation in this WebView, resets when stopped, and is not a native persistent uptime counter.

## GitHub Actions (test signing)
1. Extract the ZIP. Upload the contents of GC-V2Ray-v1 (including hidden `.github` and `.gitmodules`) into your own GitHub repository, preferably a separate test repository or branch that is not named `alpha`.
2. In Actions, choose **GC V2Ray v1 - Test APK** > Run workflow. Enable Actions if necessary.
3. If successful, download the **GC-V2Ray-v1-arm64-v8a** artifact (or universal) and extract the APK. This workflow uses debug signing, not a production key. It restores exact dependency commits from original archive commit `4a539ba9ffad81a59409302e7fa0d8f14d271f85`. Original CI is retained; it may fail separately if release signing secrets are not set or gitlinks are absent.

## Local build
Requires JDK 17+, Gradle 8.9, Android SDK platform 35/build-tools 35.0.0, Android NDK, Go (version in Xray go.mod), and network access. Restore both submodules at the pinned revisions using the commands in `.github/workflows/gc-test-apk.yml`, then run `bash build.sh`.

## Validation and limitations
The ARM64 and universal builds use debug signing. Device runtime testing is pending. [Download the APKs](docs/README.md#download-gc-v2ray-v13).

Version 1.3 uses package versionCode 224 and keeps the original module ID and data paths. Install either GC V2Ray or the original Magic V2Ray root module on a device. Use the GC V2Ray download page for updates to this test build. Back up existing configurations before switching modules or replacing an APK signed with a different key.
