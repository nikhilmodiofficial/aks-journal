# Aks

Private, offline-first Android journaling app for personal use.

## One-time setup to generate the APK

The source bundle is supplied separately because the connected GitHub file-write interface cannot upload binary archives.

1. Download `aks-journal-source.tar.xz` from this ChatGPT conversation.
2. In this repository, choose **Add file → Upload files**.
3. Upload the archive to the repository root, keeping the exact filename `aks-journal-source.tar.xz`.
4. Commit it to `main`. The **Build and publish Aks APK** workflow starts automatically.

The workflow verifies this SHA-256 before extracting the archive:

`1c848bfa4206cfca1575cc3a5328addd82a336a70f97b82ba24b753d0c7cd05f`

It then runs source checks, Android Lint, builds and verifies the debug APK, installs the source tree into this repository, and publishes the APK plus source ZIP as a GitHub Release.

## Download

After a successful run:
- **Releases:** download `app-debug.apk` for installation on your Moto G54 5G.
- **Actions → workflow run → Artifacts:** download the APK, SHA-256 file, source ZIP and lint report.

The APK is debug-signed for personal sideload testing. It is not a Play Store release build. The optional Shruti speech pack downloads only after you explicitly enable it in the app; the model is not bundled in the APK.

## Privacy

Keep this repository private. Aks is designed for local-only journal storage and does not use an app backend, account, analytics SDK, cloud AI API or sync service.
