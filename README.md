# Aks — private, offline-first journaling

Aks is a personal Android journal, designed for local storage and everyday use.

## Get the Android app

Open **[GitHub Releases](https://github.com/nikhilmodiofficial/aks-journal/releases)** and download `app-debug.apk` from the latest successful build. Verify it with the accompanying `app-debug.apk.sha256` file.

The APK is debug-signed for personal sideload testing. It is not a Play Store release build.

## Build pipeline

A push to `main` runs:
- source and design checks;
- JavaScript syntax checks;
- Android Lint;
- Gradle build for Android SDK 36;
- APK signature verification and SHA-256 generation;
- artifact upload and a versioned GitHub Release.

The workflow uses pinned GitHub Actions and the Gradle 8.14.6 build environment.

## Product and privacy

- No journal account, backend, sync, analytics, ads or cloud AI.
- Journal entries and voice notes are stored locally with encryption.
- Android on-device speech recognition is preferred; optional Shruti speech pack supports Hindi, English and Hinglish and is downloaded only when explicitly enabled.
- Offline device voices are used for text-to-speech.
- Search and Ask retrieve passages from the user's own entries; no hosted LLM is required.
- Individual and full-journal exports are available, plus encrypted backup and restore.
- Daily, weekly and fortnightly export reminders.

See [SECURITY.md](SECURITY.md), [PRIVACY_POLICY.md](PRIVACY_POLICY.md), [TERMS_OF_USE.md](TERMS_OF_USE.md) and [replica/architecture.md](replica/architecture.md).

Keep this repository private: its source is not itself encrypted journal data, but it is intended as your personal app project.
