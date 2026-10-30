# Aks test plan

## Automated checks in CI

1. `python3 scripts/audit.py` — manifest permissions, app flags, speech service query visibility, UI ID references, CSP, forbidden DOM sinks, source-map absence, reduced motion, focus and measured text contrast.
2. `node --check app/src/main/assets/www/app.js`.
3. `node --check app/src/main/assets/www/shruti-worker.js`.
4. Android Lint (`:app:lintDebug`).
5. Debug APK assembly (`:app:assembleDebug`).

## Physical Moto G54 test matrix

| ID | Test | Expected result |
|---|---|---|
| D01 | Cold launch, airplane mode | Today screen opens; no account/network prompt |
| D02 | Create text entry, force-close, reopen | Text remains and is readable |
| D03 | Use title, tags, long Hindi/English/Hinglish body | Text wraps, tags are saved, search finds words/tags |
| D04 | Start recording, deny microphone | Text journal remains usable; clear permission explanation |
| D05 | Record 30-second audio | Original audio is saved and plays after relaunch |
| D06 | Export original audio | SAF asks destination; resulting WebM plays in a capable player |
| D07 | Android on-device dictation in Hindi | Works only if Moto's on-device speech model supports Hindi; otherwise explicit fallback message |
| D08 | Android on-device dictation in English | Works only if device exposes an offline English recogniser |
| D09 | Disable/uninstall device speech service | Aks does not silently use network recognition; local Shruti path remains available |
| D10 | Install Shruti and transcribe Hindi/English/Hinglish | Model checksum passes; audio is processed locally; transcript remains editable |
| D11 | Install Shruti in airplane mode after one successful download | Cached model/runtime loads offline |
| D12 | No offline Hindi TTS voice installed | Aks explains missing voice; does not select online voice |
| D13 | Enable biometric lock, background app, resume | Device credential/biometric prompt appears before journal is shown |
| D14 | Enable screen protection | Recent-app preview/screenshot is blocked by Android secure window flag |
| D15 | Export a single PDF, DOCX and TXT | Each file opens in a compatible reader and preserves title/date/tags/text |
| D16 | Export all PDF, DOCX and TXT | All saved entries appear, separated and readable |
| D17 | Create full backup with a strong password | `.aksjournal` saved to chosen destination; backup contents are encrypted |
| D18 | Restore correct password | Journal entries and supported settings restore; app lock stays unchanged |
| D19 | Restore wrong password or modified archive | Restore fails authentication; no partial journal import |
| D20 | Daily, weekly and biweekly reminders | Notification arrives at chosen local time; tapping opens export settings; no file is saved automatically |
| D21 | Reboot/timezone change | Saved reminder is rescheduled without resetting the 14-day interval |
| D22 | Search 1,000+ entries | Results remain usable; no network requests |
| D23 | Delete one entry and delete all | Entry and associated encrypted recording are removed from app storage |
| D24 | Use TalkBack, large font and 320dp width | Labels remain understandable; content reflows; controls stay reachable |

## Manual evidence to record

For each device test, record Android version, installed Speech Services/TTS provider, language packs, test phrase, whether airplane mode was on, app version, result and any screenshots/log excerpts with journal text redacted. Do not attach private entries to bug reports.
