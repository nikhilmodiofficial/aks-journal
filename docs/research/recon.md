# Aks product recon

**Scope:** Aks is a personal Android journal inspired by the functional category of Reflectr and Dearly. This is a clean-room product: no source code, private endpoints, proprietary artwork, copy, logos or fonts are reused.

**Platform and audience:** Android 12+; first physical target is a Motorola Moto G54 5G. Intended for one person who wants a quiet, private place to write or record thoughts. It should feel composed and discreet, not like a social feed, AI toy or productivity dashboard.

**Core loop:** open Aks → write or record → save locally → revisit/search → export when the user chooses.

## Public research sources

| Source | What it establishes | Read on |
|---|---|---|
| [Reflectr FAQ](https://www.reflectr.ai/faq) | Product features, pricing FAQ, local use/sync statement and AI processing disclosure | 2026-10-30 |
| [Reflectr Google Play listing](https://play.google.com/store/apps/details?id=net.dailylabs.daily_app) | Android feature pitch and user feedback | 2026-10-30 |
| [Dearly FAQ](https://dearlyjournal.com/faq/) | Voice workflow, transcription, limits, export and analytics statements | 2026-10-30 |
| [Dearly privacy policy](https://dearlyjournal.com/privacy/) | Processing and service-provider disclosures | 2026-10-30 |
| [Dearly Android guide](https://dearlyjournal.com/guides/best-voice-journaling-apps-android/) | Published product positioning and current plan boundaries | 2026-10-30 |
| [Android SpeechRecognizer API](https://developer.android.com/reference/android/speech/SpeechRecognizer) | Platform API for on-device speech recognition | 2026-10-30 |
| [Shruti repository](https://github.com/udgamlabs/shruti) | Hindi, English and Hinglish offline ASR, runtime and model licence | 2026-10-30 |

The public product documentation, not reviewer sentiment, is the strongest evidence for the main Aks differentiators: the core journal works without cloud processing, exports are not paywalled, and reminders never export automatically.

## Screen inventory

| ID | Screen | Purpose | States to cover |
|---|---|---|---|
| S01 | Today | One-tap writing/recording and recent entries | Empty, populated, permission denied, save failure |
| S02 | Journal | Browse, search and open entries | Empty, results, no results, long titles |
| S03 | Ask | Search journal content and return dated passages | Empty prompt, matches, no match |
| S04 | Editor | Text, tags, voice recording, dictation, playback and read-aloud | New, saved, autosaving, recording, permission denied, error |
| S05 | Entry detail | Read, play, edit and export one entry | Text only, audio attached, empty text |
| S06 | Settings | Offline engines, privacy, lock, export and reminders | Permission missing, model absent/installed, voice absent, reminder off/on |
| S07 | Privacy & terms | Explain storage, speech, export, deletion and limits | Static |

## Main flows

- **F01 Write:** S01 → S04 → auto-save → S05/S02.
- **F02 Record:** S01/S04 → microphone permission → recording → encrypted local audio → optional local transcript → saved entry.
- **F03 Dictate:** S04 → explicit Android on-device recogniser → transcript inserted for review. If unavailable, record audio and run Shruti locally after installing the optional speech pack.
- **F04 Revisit:** S02 search or S03 local retrieval → S05.
- **F05 Export one:** S05 → choose PDF/DOCX/TXT or original audio → Android document picker → user-selected destination.
- **F06 Export all:** S06 → PDF/DOCX/TXT or password-encrypted `.aksjournal` backup → document picker.
- **F07 Reminder:** S06 choose daily/weekly/biweekly, weekday where relevant and time → Android notification at the chosen time → tap opens S06. Nothing is exported without a separate user action.
- **F08 Restore:** S06 → choose backup → enter backup password → authenticate and validate complete archive → merge entries and restore supported settings.

## Component inventory

- Primary/secondary/danger buttons, icon buttons and bottom navigation.
- Text inputs, multi-line editor, search and selects.
- Journal rows, empty states, audio strip, small tag chips.
- Confirmation dialog, export picker dialog, notification and toast.
- Native permission prompts, document picker, biometric prompt and TTS engine.

## Data model (inferred and then implemented)

`Entry`: `id`, `title`, `body`, `created_at`, `updated_at`, `mood`, `tags[]`, `audio_file`, `duration_ms`. The app caps individual text fields and tag count/length. The full local journal is encrypted as one JSON document; audio is encrypted separately per entry.

**Out of scope by design:** user accounts, cloud sync, collaboration, social profiles, public feeds, AI personalities, cloud-generated commentary, advertising, payments and third-party tracking. The Ask screen is deterministic local retrieval, not a generative LLM.

**Size:** medium. The UI and local journal are straightforward; native speech service variance, robust audio handling, encrypted portable backups and scheduled reminders are the riskier parts. Real handset testing remains mandatory.
