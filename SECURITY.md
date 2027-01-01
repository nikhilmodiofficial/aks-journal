# AKS Security

AKS runs entirely on one device and has no account. It eliminates server-side attack surface rather than defending it: there is no backend, login, cloud sync, analytics, ads, crash SDK, or cloud AI.

## Security Controls

- **Data at rest**
  - Entries and meaning-search vectors are stored in a **SQLCipher** database.
  - The database passphrase is 32 random bytes, wrapped by an AES-256-GCM key in Android Keystore and stored in `noBackupFilesDir`.
  - Voice recordings are encrypted per file with the Android Keystore key; decrypted playback happens directly from memory.
  - Android cloud and device-transfer backups are disabled (`allowBackup="false"` plus `data_extraction_rules.xml`).
- **Encrypted backups**
  - Each `.aksbackup` file uses a random salt and PBKDF2-HMAC-SHA256 with 600,000 iterations.
  - Every record is sealed with AES-256-GCM using a fresh 12-byte `SecureRandom` nonce and authenticated associated data (record index and type).
  - An authenticated end record detects truncation, reordering, and tampering (covered by `BackupCodecTest`).
  - AKS never stores your backup password.
- **App lock & screen privacy**
  - Optional Class-3 biometric or device-credential lock with configurable relock timeout.
  - `FLAG_SECURE` is enabled by default to hide journal content from screenshots, screen recordings, and the recent-apps switcher.
- **Minimal exported surface**
  - Only `.MainActivity` and `.RecordTileService` are exported; the tile requires `BIND_QUICK_SETTINGS_TILE`.
  - External intents cannot start recording without a per-install random token shared only with AKS's own tile service (`MainActivity.tileToken`).
  - Broadcast receivers and `RecordingService` are non-exported; `PendingIntent` instances are immutable.
- **Native on-device speech engine (TinyASR)**
  - Speech recognition runs natively in-process via Rust + C/JNI (`libtinyasr_jni.so`) with zero `WebView`, zero JavaScript engine, and zero calls to Google Speech / `RecognitionService`.
  - Native model handles are reference-counted (`NativeLease`) so concurrent live dictation and background voice-note conversion cannot trigger a use-after-free.
  - All speech models (`en-ru-uk.tzf`, `hi-mr-ur.tzf`, `tinylid.bin`, `silero_vad.onnx`, `tinypar.tpar`) and the Rust library are pinned to exact commits and verified by git blob hash at build time before LZMA2 packing.
- **Network: none**
  - `AndroidManifest.xml` explicitly removes `INTERNET`, `ACCESS_NETWORK_STATE`, and `ACCESS_WIFI_STATE` via `tools:node="remove"` so no transitive library can add them.
  - CI fails the build if `aapt2 dump permissions` finds any network permission on the final release APK, and `scripts/check.py` forbids networking imports (`java.net`, HTTP clients, Firebase) in app source code.
  - All models are fetched and checksum-verified strictly at **build time**; the installed app downloads nothing.
- **Sharing & logging**
  - Only an explicit Share or Copy moves title/body text out of AKS. Clipboard copies are marked `EXTRA_IS_SENSITIVE`.
  - Daily reminder notifications never display entry text and use `VISIBILITY_PRIVATE`.
  - `scripts/check.py` and Semgrep forbid `Log.*`, `println`, and `printStackTrace` in app code, and R8 strips verbose/debug/info log calls from release builds.

## Repository & CI Hardening

- All GitHub Actions are pinned to full 40-character commit SHAs, with `contents: read` by default. Write permissions are scoped strictly to the release/artifact publishing jobs.
- Every push and PR runs:
  1. Static privacy & security guardrails (`scripts/check.py`)
  2. Semgrep (`p/kotlin`, `p/java`, `p/secrets`, `p/github-actions`, and `.semgrep.yml`)
  3. Unit tests (`BackupCodecTest`, `SearchTest`, `MeaningTest`, `CleanupAndInsightsTest`, `SpeechLanguagesTest`)
  4. Android Lint (`:app:lintRelease`)
  5. Minified, non-debuggable ARM64-only release build (`:app:assembleRelease`)
  6. Native end-to-end TinyASR + TinyLID audio transcription smoke test (`scripts/test_tinyasr_e2e.c`)
  7. APK signature, non-debuggable, zero-network-permission, ABI, and uncompressed model asset verification (`apksigner` + `aapt2`)
- Dependabot monitors Gradle and GitHub Actions weekly.
- Signing keys live solely in GitHub Actions secrets; no secrets are committed.

## Reporting a Vulnerability

Please **do not** open a public GitHub issue for security vulnerabilities.

Use GitHub's **Security → Advisories → Report a vulnerability** (Private Vulnerability Reporting) on this repository so we can investigate and ship a fix before public disclosure.
