# AKS

A private journal for Android with no internet access at all. You can speak or type entries in Hindi, English or Hinglish. AKS has no account, no server, no analytics and no cloud AI, and it does not hold Android's INTERNET permission, so it cannot send anything anywhere. Anyone can check that in the app's permissions.

## Three ways to save

- **Voice note.** Saves only the audio, compressed as AAC at 32 kbps (about 14 MB per hour). You can convert it to text later.
- **Write.** A typed entry.
- **Speak to text.** You speak and the words appear as you talk. The audio is kept too, so you can remove it later.

When audio starts to take up space, open **Settings → Storage**. From there you can convert voice notes to text and remove the audio, either one at a time or all at once.

## Install

Open **Releases** and download `aks.apk` from the newest build. Its SHA-256 is attached alongside it.

Before you install over the old ChatGPT-built version, open that version and take a full backup. AKS migrates the old vault on first launch, and it can also restore old `.aksjournal` backups.

## How it works

| Part | Choice |
|---|---|
| UI | Kotlin + Jetpack Compose, one activity, Newsreader typeface, ink/bone/oxblood palette |
| Storage | SQLCipher database. Its key is random and wrapped by an Android Keystore AES-256-GCM key |
| Audio | 16 kHz mono, AAC in .m4a. Each file is encrypted with a Keystore key |
| Speech to text | Native on-device **TinyASR** (Telegram / dkaraush, Apache-2.0) via Rust + JNI with Silero VAD and TinyPar. Bundles both English (`en-ru-uk.tzf.gz`) and Hindi (`hi-mr-ur.tzf.gz`) INT4 models at build time, verified by checksum. Zero Google Speech / ML Kit or WebView |
| Read aloud | The phone's offline Hindi/English voices |
| Ask your journal | Two searches fused: your words (Hinglish spelling folding, date phrases like "pichhle hafte") and meaning (potion-base-8M static embeddings, 7.7 MB, vectors kept in the encrypted database). Answers are your own sentences, marked; nothing is generated. See [docs/meaning-search.md](docs/meaning-search.md) |
| Related entries | Under each entry, up to three earlier entries close in meaning |
| Tidy up | Rule-based clean-up you accept or reject: filler sounds, repeated words, spacing, capitals. Hindi and Hinglish words are never changed |
| Share and copy | Android's share sheet (ChatGPT, Claude, anything) or a clipboard copy marked sensitive. Only title and text; a one-time notice explains that the text leaves AKS |
| Snapshot | Streaks, days written, words, moods and tags, computed on the phone each time you look. Nothing about usage is recorded |
| Daily reminder | One notification at a time you choose, skipped on days you have written. It never shows entry text |
| Export | TXT, DOCX and PDF for one entry or all entries. Encrypted backups use PBKDF2 (600k iterations) and AES-GCM per record |
| Reminders | Export reminders daily, weekly or fortnightly |

## Build

CI is the source of truth. `.github/workflows/aks-android.yml` runs these steps in order:

1. Static guardrails (`scripts/check.py`)
2. Semgrep
3. Native TinyASR Rust build (`arm64-v8a`, `x86_64`)
4. Unit tests
5. Android Lint
6. Minified release build
7. APK signature check, and a check that the APK is not debuggable

A push to `main` publishes a GitHub Release.

To build locally you need JDK 17, Rust + Android targets, Android SDK 36, NDK 27.2.12479018, CMake 3.22.1, and Gradle 8.14.6. Run `gradle :app:assembleRelease`.

### Release signing (one-time)

An APK can install over an earlier one only if both are signed with the same key. To set that up:

1. Create a key once: `keytool -genkeypair -v -keystore aks.jks -alias aks -keyalg RSA -keysize 4096 -validity 10000`
   - `keytool` comes with any JDK (for example Eclipse Temurin 17). On Windows, run it from a normal (not administrator) PowerShell in a folder you own, such as `cd $HOME\Documents`; an administrator window opens in `C:\Windows\system32`, where the file cannot be written.
   - Windows, to copy the key for the secret below: `[Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\Documents\aks.jks")) | Set-Clipboard`
2. Keep `aks.jks` and its password somewhere safe outside this repo. If you lose them, future updates will need a fresh install.
3. Add these repository secrets:
   - `AKS_KEYSTORE_B64`: the output of `base64 -w0 aks.jks`
   - `AKS_KEYSTORE_PASSWORD`: the key's password
   - `AKS_KEY_ALIAS`: optional, defaults to `aks`

See [SECURITY.md](SECURITY.md), [PRIVACY_POLICY.md](PRIVACY_POLICY.md) and [TERMS_OF_USE.md](TERMS_OF_USE.md). Product research is in `docs/research/`.
