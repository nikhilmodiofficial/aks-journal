# Changelog

All notable changes to AKS are documented in this file. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [1.2.1] - 2027-01-01

### Added
- **Cross-script Hinglish search (`Search.kt` + DB v4 FTS rebuild):** Roman Hinglish queries (*"papa ki tabiyat"*, *"aaj subah"*) now match Devanagari transcripts and vice versa.
- **Optional Roman Hinglish output (`HinglishScript.toRoman`):** Toggle between `Devanagari + English` and `Roman (aaj meeting)` in Settings → Speech for easier editing on English keyboards.
- **Pause & Resume recording** on `CaptureScreen` (freezes timer and mic capture without ending the entry).
- **Continue speaking** microphone button inside `EntryScreen` to dictate additional thoughts into any existing entry.
- **Per-recording language picker (`Hinglish` | `English` | `हिन्दी`)** right on the voice-note card.
- **Background foreground service (`dataSync`) + Cancel button** for long voice-note transcriptions so Android doesn't kill them in the background.
- **Warming-up indicator** on `CaptureScreen` and **live open-turn TinyLID tracking** to eliminate the Devanagari → English partial flicker.
- **Clearer screenshot-protection copy** in the first-run tour and Settings → Privacy.

## [1.2.0] - 2027-01-01

### Added
- **Native on-device TinyASR engine** (Rust + C/JNI) replacing both Android's on-device `SpeechRecognizer` and the Shruti WebView/WASM runtime.
- **Dual-Stream Acoustic-Gated Hinglish Fusion (default)** combining parallel Hindi + English live streams, turn-level acoustic TinyLID arbitration, sub-turn millisecond timestamp gap splicing (rescuing mid-sentence language switches), curated + personal-journal context biasing, and windowed per-span TinyLID merging (`HinglishMerger`) for saved voice notes.
- **Bundled TinyLID (`tinylid.bin`)**, Silero VAD (`silero_vad.onnx`), and TinyPar (`tinypar.tpar`) for automatic language identification, punctuation, and paragraphing.
- **Streaming `MediaCodec` audio decoding (`AudioCodec.decodeToPcmStream`)** so multi-hour voice notes transcribe in constant ~640 KB heap memory.
- **Background model pre-warming** on startup, adaptive `lowCpu` mode, and reference-counted native handles (`NativeLease`) for safe concurrent sessions.
- **Lossless LZMA2 (XZ) model compression** (`org.tukaani:xz`) for all bundled speech and embedding models, plus **ARM64-only (`arm64-v8a`)** release APKs.
- **Native E2E TinyASR + TinyLID audio transcription test** and Rust static library caching in CI.
- Open-source repository structure (`LICENSE`, `NOTICE`, `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`, `CHANGELOG.md`, issue & PR templates).

### Removed
- Android `SpeechRecognizer` / `RecognitionService` manifest query.
- Hidden 1 px `WebView`, `androidx.webkit`, and bundled Shruti/Needle WASM assets.
- `x86_64` native libraries from release APKs (retained in debug builds for CI emulators).

## [1.1.0] - 2026-11-01

### Preserved
- Preserved untouched at git tag `v1.1.0-android-speech` and branch `archive/v1-android-speech` (Android on-device `SpeechRecognizer` + Shruti WebView fallback).

### Added
- Offline-only Android journal with SQLCipher + Keystore encryption, `potion-base-8M` hybrid meaning search, encrypted `.aksbackup` archives, PDF/DOCX/TXT export, daily & backup reminders, and zero `INTERNET` permission.
