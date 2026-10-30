# Aks architecture

## Decision

A native Android shell (Kotlin) hosts a bundled HTML/CSS/vanilla-JavaScript interface through `WebViewAssetLoader`. The browser UI runs at the app's local HTTPS asset origin. Native Android owns permissions, speech APIs, biometric prompts, encrypted files, SAF export/restore and reminders.

There is **no server, SQL database, account system, auth token, public API, webhook, cloud storage or sync service**. This is simpler and safer for one person's offline journal than adding Supabase/Postgres and then trying to secure a service the user does not need.

## Components

| Layer | Implementation | Reason |
|---|---|---|
| UI | Bundled HTML/CSS and vanilla JS | Small, fast, no framework runtime |
| Native shell | Kotlin Activity + WebViewAssetLoader | Access Android platform capabilities without remote hosting |
| Local data | Encrypted JSON journal file via `AtomicFile` | Simple single-user store; no SQL injection surface |
| Audio | AES-GCM encrypted files in app-private storage | Keep recordings separate and locally encrypted |
| Local key | Android Keystore AES-256-GCM key | Key material is not stored beside journal files |
| Native speech | `SpeechRecognizer.createOnDeviceSpeechRecognizer()` | Explicitly selects device recogniser |
| Speech fallback | Shruti 29.5 MB model + pinned WASM engine | Hindi/English/Hinglish offline transcription after explicit install |
| TTS | Android TextToSpeech offline voices | Avoid a large synthetic voice pack |
| Exports | Android Storage Access Framework | User chooses the destination and provider |
| Reminders | Inexact AlarmManager + notification | No server scheduler and no exact-alarm privilege |
| Lock | AndroidX BiometricPrompt | Reuse platform credential management |

## Storage schema

Root file: `{ schemaVersion: 1, entries: Entry[] }`.

`Entry` fields: `id` (random UUID), `title` (<=160 chars), `body` (<=40,000 chars), `created_at`, `updated_at`, `mood` (reserved, short string), `tags` (<=20, each <=40 chars), `audio_file` (app-owned filename only), and `duration_ms` (<=1 hour). Root encrypted bytes are atomically replaced. Each voice note is encrypted independently. The app caps root size and individual audio size.

Portable backup: `AKSB` magic + version + random salt + random IV + AES-256-GCM ciphertext. PBKDF2-HMAC-SHA256 (310,000 rounds) derives a key from a user-entered passphrase. The encrypted payload contains an allow-listed ZIP: `manifest.json`, `journals.json`, `settings.json`, and `audio/<validated-id>.webm`. Restore decrypts into an encrypted temporary staging file, verifies the GCM tag, then validates all ZIP entries and sizes before merging. The backup password is never saved.

## Native bridge surface

The only JavaScript interface is `AndroidBridge`, available to the bundled app asset origin. Methods cover device info, entries, audio, speech, TTS, exports, backup restore, reminders and local privacy controls. Inputs are length-bounded and IDs/formats are allow-listed. The WebView rejects all non-GET resource requests, external origins, file/content access, mixed content and DOM storage.

## Permissions

- `RECORD_AUDIO`: only after the user starts recording or dictation.
- `INTERNET`: only for the explicit optional Shruti model download. No journal upload endpoint.
- `POST_NOTIFICATIONS`: only for export reminder notifications.
- `RECEIVE_BOOT_COMPLETED`: reschedule a user-configured local reminder after restart.

No contacts, location, camera, photos, SMS, phone, calendar or storage-wide permission.

## Scale path

For personal use, the JSON store is intentionally simple and capped at 64 MB / 50,000 entries. If Aks ever needs large libraries or multiple users, migrate behind a repository interface to a properly tested local SQLite database first. A server and RLS should be introduced only if the product gains an explicit sync requirement; do not pre-build cloud infrastructure now.

## Non-goals

No microservices, API gateway, JWTs, CORS configuration, CSRF tokens, SQL ORM, multi-tenant RLS, webhook receiver, CDN, analytics, payment provider or background export service. These controls are not omitted accidentally; the relevant attack surface does not exist in this product model.
