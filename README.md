# Aks — a private journal for your own words

Aks is a small, offline-first Android journal. It is designed for one person and one device, not for accounts, teams, social sharing or cloud sync.

## What is in this build

- Quick text entries, a distraction-light editor and automatic local saving.
- Original voice notes saved in app-private storage and encrypted at rest.
- Phone-provided on-device speech recognition when Android exposes it. Aks explicitly creates the on-device recogniser; it does not silently switch to a network recogniser.
- Optional Shruti speech pack for Hindi, English and Hinglish. It is fetched only after you tap Install, checksum-verified and then used locally. Its model is 29.5 MB. Audio is not sent to the model host.
- Offline text-to-speech voices only. Aks does not use a voice that reports a network requirement. Roman-script Hinglish may be read with the installed English voice; pronunciation depends on the device voice.
- Local keyword retrieval over your own entries. The Ask screen shows matching passages and dates; it is not an LLM and does not invent memories.
- Individual and whole-journal PDF, DOCX and TXT exports through Android's Save document picker.
- Full encrypted backup/restore (`.aksjournal`) containing entries, settings and original audio (up to 16 recordings / 128 MB total per backup). A password is required; the app cannot recover a forgotten backup password.
- Daily, weekly or fortnightly export reminders. Android schedules these as inexact alarms, so battery optimisation or Doze may delay them. Reminders only open the export screen; they never export automatically.
- Optional biometric/device-credential app lock and screenshot/recent-app privacy protection.

## Privacy model

There is no account, backend, sync, analytics, ads, payment processor or journal upload endpoint. Journal text is stored in an AES-GCM encrypted app-private file. Recordings are separately encrypted before being saved. The encryption key for local data is held by Android Keystore. Android automatic app backup is disabled.

The only network capability is used when you explicitly install the optional Shruti speech pack. This makes a request to Hugging Face for a public model file; the request can reveal normal network metadata such as your IP address to the file host. Journal text, recordings and transcripts are not sent. The rest of the app is designed to work offline.

Normal PDF, Word and text exports are intentionally readable files. Android asks you to select a destination. They are outside Aks's encrypted storage once saved. The full `.aksjournal` backup is encrypted.

## Build

Requirements:

- JDK 17
- Android SDK Platform 36 and Build Tools available to Gradle
- Gradle 8.14.6 (the included lightweight `gradlew` helper downloads it and verifies its pinned SHA-256 checksum)
- Internet access during the first build to resolve Maven dependencies and fetch the pinned Shruti WebAssembly runtime files

```bash
./gradlew :app:assembleDebug
```

Windows:

```bat
gradlew.bat :app:assembleDebug
```

APK output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

The optional 29.5 MB Shruti model is not bundled in the APK. The smaller WebAssembly inference runtime is fetched during build from a pinned upstream commit and checked against Git blob hashes. The model is fetched by the app only after the user requests it and is verified by SHA-256.

## Device target

The app's minimum Android API is 31. It is intended to be smoke-tested on the Motorola Moto G54 5G, but native speech service availability and offline TTS voices depend on the specific firmware and installed Android speech services. The build workflow creates a debug-signed APK for personal sideload testing; it is not a Play Store release-signed artifact. The app reports whether the on-device recogniser is exposed and provides the Shruti fallback.

## Architecture

- Kotlin Android Activity + AndroidX WebKit WebViewAssetLoader for a bundled, same-origin UI.
- Small HTML/CSS/vanilla JavaScript UI. No frontend framework or runtime package manager.
- Android bridge for the native speech APIs, local encrypted storage, document picker, biometric prompt and reminders.
- One local encrypted JSON journal store plus encrypted audio files. No SQL database or API server.
- One single-thread executor for disk/crypto/model-download work; no service mesh, microservices or external job queue.

See `replica/architecture.md`, `SECURITY.md` and `replica/security/checklist.md` for design rationale and security scope.


## GitHub build

See [`REPOSITORY_SETUP.md`](REPOSITORY_SETUP.md) to place Aks in its own private repository. A push to `main` triggers source checks, Gradle dependency-graph submission, Android Lint and a debug APK build. Download the `aks-moto-g54-debug-apk` artifact from the successful Actions run. Enable Dependency Graph and Dependabot security updates in the new repository settings.
