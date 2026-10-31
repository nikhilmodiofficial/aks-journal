# Aks

A private journal for Android that works fully offline. You can speak or type entries in Hindi, English or Hinglish. Aks has no account, no server, no analytics and no cloud AI.

## Three ways to save

- **Voice note.** Saves only the audio, compressed as AAC at 32 kbps (about 14 MB per hour). You can convert it to text later.
- **Write.** A typed entry.
- **Speak to text.** You speak and the words appear as you talk. The audio is kept too, so you can remove it later.

When audio starts to take up space, open **Settings → Storage**. From there you can convert voice notes to text and remove the audio, either one at a time or all at once.

## Install

Open **Releases** and download `aks.apk` from the newest build. Its SHA-256 is attached alongside it.

Before you install over the old ChatGPT-built version, open that version and take a full backup. Aks migrates the old vault on first launch, and it can also restore old `.aksjournal` backups.

## How it works

| Part | Choice |
|---|---|
| UI | Kotlin + Jetpack Compose, one activity, Newsreader typeface, ink/bone/oxblood palette |
| Storage | SQLCipher database. Its key is random and wrapped by an Android Keystore AES-256-GCM key |
| Audio | 16 kHz mono, AAC in .m4a. Each file is encrypted with a Keystore key |
| Speech to text | The phone's on-device recogniser if it has one. Otherwise the optional Shruti pack (about 31 MB, checked by SHA-256), which runs in an isolated WebView |
| Read aloud | The phone's offline Hindi/English voices |
| Ask your journal | Local search with Hinglish spelling folding and date phrases ("pichhle hafte", "last March"). There is no language model, so it cannot make things up |
| Export | TXT, DOCX and PDF for one entry or all entries. Encrypted backups use PBKDF2 (600k iterations) and AES-GCM per record |
| Reminders | Export reminders daily, weekly or fortnightly |

## Build

CI is the source of truth. `.github/workflows/aks-android.yml` runs these steps in order:

1. Static guardrails (`scripts/check.py`)
2. Semgrep
3. Unit tests
4. Android Lint
5. Minified release build
6. APK signature check, and a check that the APK is not debuggable

A push to `main` publishes a GitHub Release.

To build locally you need JDK 17, Android SDK 36 and Gradle 8.14.6. Run `gradle :app:assembleRelease`.

### Release signing (one-time)

An APK can install over an earlier one only if both are signed with the same key. To set that up:

1. Create a key once: `keytool -genkeypair -v -keystore aks.jks -alias aks -keyalg RSA -keysize 4096 -validity 10000`
2. Keep `aks.jks` and its password somewhere safe outside this repo. If you lose them, future updates will need a fresh install.
3. Add these repository secrets:
   - `AKS_KEYSTORE_B64`: the output of `base64 -w0 aks.jks`
   - `AKS_KEYSTORE_PASSWORD`: the key's password
   - `AKS_KEY_ALIAS`: optional, defaults to `aks`

See [SECURITY.md](SECURITY.md), [PRIVACY_POLICY.md](PRIVACY_POLICY.md) and [TERMS_OF_USE.md](TERMS_OF_USE.md). Product research is in `docs/research/`.
