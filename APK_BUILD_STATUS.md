# Aks APK build status

**Source:** prepared. **APK:** not yet compiled in the current ChatGPT container. Source/UI checks are not a substitute for Gradle compilation, Android Lint or physical-device acceptance.

## Build from GitHub

The repository workflow `.github/workflows/aks-journal-apk.yml` runs on every push to `main` and can also be started manually from **Actions → Aks Android APK → Run workflow**. It runs source checks, Android Lint, builds a debug APK, verifies its APK signature and uploads `app-debug.apk` as the `aks-moto-g54-debug-apk` artifact for 30 days.

To download: open the successful GitHub Actions run, scroll to **Artifacts**, and download `aks-moto-g54-debug-apk`.

## Build locally

Requirements:

- JDK 17
- Android SDK Platform 36 and Build Tools 36.0.0
- Gradle 8.14.6 (the included `gradlew` downloads Gradle 8.14.6 and verifies its pinned official SHA-256 checksum)

Run from the project root:

```bash
./gradlew :app:lintDebug :app:assembleDebug
```

Windows:

```bat
gradlew.bat :app:lintDebug :app:assembleDebug
```

Output: `app/build/outputs/apk/debug/app-debug.apk`.

The Gradle task fetches the small Shruti WebAssembly runtime from a pinned commit and verifies Git blob hashes. The 29.5 MB model itself is not bundled; Aks downloads it only after the user explicitly chooses Install, then validates exact size and SHA-256.

## Important signing note

GitHub's debug APK is automatically signed with that runner's debug key. A new GitHub-hosted run may use a different debug key, so Android may refuse an in-place update over an older build. Export an encrypted Aks backup before replacing the APK. A stable release-signing key should only be added later through private repository secrets; never commit a keystore or passwords.

## Physical acceptance still required

Install the APK on the Motorola Moto G54 5G and complete `replica/test-plan.md`. In particular, verify native on-device Hindi/English dictation, Shruti Hinglish fallback, offline TTS availability, recording interruptions, local notification timing, biometric unlock, export destinations and encrypted restore. No handset test has been performed by this build environment.
