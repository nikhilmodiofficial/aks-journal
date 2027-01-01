# AKS

**A private Android journal that never touches the internet.**

Speak or write in **Hinglish, Hindi, or English**. Your entries stay encrypted on your phone—no account, no cloud sync, no analytics, no ads, and no cloud AI ever reads a word you write. AKS does not even request Android's `INTERNET` permission, and CI fails the build if any dependency ever tries to add it.

[![CI](https://github.com/nikhilmodiofficial/aks-journal/actions/workflows/aks-android.yml/badge.svg)](https://github.com/nikhilmodiofficial/aks-journal/actions/workflows/aks-android.yml)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
![Android 12+](https://img.shields.io/badge/Android-12%2B%20(API%2031)-3DDC84)
![Network: None](https://img.shields.io/badge/INTERNET%20permission-Removed-critical)

---

## Why AKS?

Most journaling and voice-note apps upload your most personal thoughts to cloud servers and third-party AI APIs. AKS takes the opposite approach: **remove the server entirely**.

- **Zero network access, mechanically enforced:** `INTERNET`, `ACCESS_NETWORK_STATE`, and `ACCESS_WIFI_STATE` are stripped from `AndroidManifest.xml` via `tools:node="remove"` and verified on every built APK in CI.
- **Hardware-backed local encryption:** Entries live in a **SQLCipher** database whose random 256-bit key is wrapped by **Android Keystore (AES-256-GCM)**. Voice recordings are encrypted per file.
- **100% on-device speech-to-text (no Google Speech / ML Kit):** Powered natively by **TinyASR** (Rust + ARM64 NEON JNI) with bundled English, Hindi, TinyLID, Silero VAD, and TinyPar models.
- **Built for real Hinglish & long recordings:** Dual-Stream Acoustic-Gated Hinglish Fusion runs parallel Hindi + English TinyASR streams with turn-level acoustic TinyLID arbitration, millisecond mid-sentence gap splicing, and curated + personal vocabulary context biasing; saved voice notes stream in constant RAM (~640 KB heap, multi-hour capable) with per-span windowed TinyLID verification.
- **Private meaning search (not generative AI):** Hybrid keyword + static embedding search (`potion-base-8M`, 7.7 MB int8) finds past entries by meaning. Answers are always your own highlighted sentences—nothing is ever generated.

---

## Features

- **Three capture modes:**
  - **Voice note** — Records 16 kHz mono AAC (~14 MB/hr), encrypted on disk. Convert to text later whenever you like.
  - **Speak to text** — Live on-device transcription in **Hinglish**, **English**, or **हिन्दी**, with punctuation, paragraphs, and automatic audio fallback if anything interrupts.
  - **Write** — Distraction-free editor that autosaves locally.
- **Ask your journal & Related entries** — Date-aware search (*"pichhle hafte"*, *"last month"*), Hinglish spelling folding, and local semantic search.
- **Storage cleanup** — Open **Settings → Storage** to convert voice notes to text and delete raw audio one by one or in bulk.
- **Rule-based Tidy Up** — Removes filler sounds and fixes spacing/capitalization with a preview diff. Hindi and Hinglish words are never altered.
- **Privacy controls** — Biometric/PIN app lock with configurable timeout, `FLAG_SECURE` screenshot blocking, sensitive-flagged clipboard copies, and offline-only TTS read-aloud.
- **You own your data** — Export selected entries or your whole journal to **PDF, DOCX, or TXT**, or create password-encrypted `.aksbackup` archives (AES-256-GCM + PBKDF2-HMAC-SHA256, 600,000 iterations).

---

## Install & Verify

1. Open [**Releases**](https://github.com/nikhilmodiofficial/aks-journal/releases) and download `aks.apk` and `aks.apk.sha256` from the latest release.
2. Verify the SHA-256 checksum before installing:
   ```bash
   sha256sum -c aks.apk.sha256
   ```
3. *(Optional)* Verify for yourself that the APK holds **zero network permissions**:
   ```bash
   aapt2 dump permissions aks.apk
   ```

> **Upgrading from an older AKS build?** Take an encrypted backup in **Settings → Export and backup** first. AKS migrates the legacy vault on first launch and can restore older `.aksjournal` backups.

---

## Architecture & Tech Stack

| Layer | Implementation |
|---|---|
| **UI** | Kotlin + Jetpack Compose (single `FragmentActivity`), Newsreader + IBM Plex Sans typefaces |
| **Database** | SQLCipher (`sqlcipher-android`) with 32-byte random passphrase wrapped in Android Keystore AES-256-GCM |
| **Audio** | 16 kHz mono AAC (`.m4a`), per-file Keystore encryption, streaming `MediaCodec` decoder (`~640 KB` RAM) |
| **Speech-to-Text** | Native Rust **TinyASR** (`dkaraush/tinyasr`, Apache-2.0) via C/JNI (`arm64-v8a`), Silero VAD (MIT), TinyLID, TinyPar, personal context biasing, and Hinglish dual-model rescue/merging |
| **Meaning Search** | `potion-base-8M` (MIT) quantized to int8 (`AKSV` format), compressed with LZMA2 (`org.tukaani:xz`), vectors stored inside SQLCipher |
| **Model Packaging** | All models pinned by commit & git blob SHA at build time, re-compressed with lossless LZMA2 (XZ preset 6), stored uncompressed inside the APK (`noCompress`) |
| **Security & CI** | `scripts/check.py` static guardrails, Semgrep (`p/kotlin`, `p/java`, `p/secrets`, `p/github-actions`, `.semgrep.yml`), unit tests, Android Lint, native E2E TinyASR/TinyLID audio test, `apksigner` & `aapt2` APK verification |

---

## Project Structure

```text
├── app/
│   ├── build.gradle.kts              # Checksum-pinned model bundling, LZMA2 packing, CMake & release config
│   └── src/main/
│       ├── cpp/                      # C/JNI bridge (tinyasr_jni.c, CMakeLists.txt) linking native libtinyasr.a
│       ├── java/app/aks/journal/     # Core engine: Speech, Audio, JournalDb, Crypto, Meaning, Search, Backup
│       └── java/app/aks/journal/ui/  # Jetpack Compose screens & theme
├── docs/
│   └── meaning-search.md             # Local hybrid semantic search design & thresholds
├── scripts/
│   ├── check.py                      # Static privacy & security guardrails
│   ├── test_tinyasr_e2e.c            # Native E2E audio transcription + TinyLID smoke test
│   └── shots.sh                      # Emulator screenshot harness
└── .github/workflows/aks-android.yml # Full CI/CD pipeline (checks, tests, E2E audio, APK verify, release)
```

---

## Building from Source

CI (`.github/workflows/aks-android.yml`) is the source of truth. To build locally you need:
- **JDK 17** (Eclipse Temurin recommended)
- **Rust stable** with Android target `aarch64-linux-android` (plus `x86_64-linux-android` for debug emulators)
- **Android SDK 36**, **NDK 27.2.12479018**, **CMake 3.22.1**, and **Gradle 8.14.6**

Build native `libtinyasr.a` (see the `Build native TinyASR static libraries` step in `.github/workflows/aks-android.yml`), then run:

```bash
python3 scripts/check.py
gradle :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
```

### Release Signing (Maintainers)

An APK can update an existing install only when signed with the same keystore:

1. Generate once:
   ```bash
   keytool -genkeypair -v -keystore aks.jks -alias aks -keyalg RSA -keysize 4096 -validity 10000
   ```
2. Store `aks.jks` and its password safely outside the repository.
3. Configure GitHub Actions repository secrets:
   - `AKS_KEYSTORE_B64` — base64-encoded `aks.jks`
   - `AKS_KEYSTORE_PASSWORD` — keystore password
   - `AKS_KEY_ALIAS` — optional (defaults to `aks`)

---

## Legacy Speech Engine Archive

Before migrating to 100% native TinyASR in `v1.2.0`, AKS used Android's on-device `SpeechRecognizer` with a WebView/WASM Shruti fallback (`v1.1.0`). That snapshot is preserved untouched at tag [`v1.1.0-android-speech`](https://github.com/nikhilmodiofficial/aks-journal/releases/tag/v1.1.0-android-speech) and branch `archive/v1-android-speech` for comparison and benchmarking.

---

## Contributing, Security & Legal

- **Contributing:** See [CONTRIBUTING.md](CONTRIBUTING.md) and our [Code of Conduct](CODE_OF_CONDUCT.md).
- **Security & Privacy:** See [SECURITY.md](SECURITY.md), [PRIVACY_POLICY.md](PRIVACY_POLICY.md), and [TERMS_OF_USE.md](TERMS_OF_USE.md).
- **Changelog:** See [CHANGELOG.md](CHANGELOG.md).
- **Third-Party Notices:** See [NOTICE](NOTICE).

## License

AKS is free and open-source software licensed under the **GNU General Public License v3.0 or later (`GPL-3.0-or-later`)**. See [LICENSE](LICENSE) for full terms.
