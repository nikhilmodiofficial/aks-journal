# Aks build log

## Vertical slice

- [x] App opens into Today without account or onboarding wall.
- [x] Quick note writes to the device's encrypted store.
- [x] Voice recording is encrypted and attached to an entry.
- [x] Entry list reads from the local store.

## Must-have pass

- [x] Local search and Ask retrieval.
- [x] Tags and per-entry reading view.
- [x] Android on-device dictation path.
- [x] Optional Shruti local fallback and model checksum validation.
- [x] Offline TTS voice filtering.
- [x] Individual and whole-journal exports.
- [x] Encrypted full backup and restore.
- [x] Daily/weekly/biweekly reminders.
- [x] Biometric/device-credential lock and screen protection.

## Engineering constraints

- One native Activity, one encrypted data store and one small web UI.
- No framework bundle, API server, account provider, analytics or ad SDK.
- UI text is inserted with text nodes; no HTML string rendering.
- Storage writes are bounded; backup restore is allow-listed and authenticated.

## Remaining verification

The project still needs a real Android build and a physical Moto G54 smoke test. See `test-plan.md` and `bugs.md`; no device behaviour is claimed as physically verified until that test is completed.
