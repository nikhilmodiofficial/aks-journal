# Changelog

All notable changes to AKS are documented in this file. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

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
