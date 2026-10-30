# Aks Privacy Policy

**Last updated: 30 October 2026**

Aks is a personal, offline-first journal for Android. It has no account, cloud sync, social profile, advertising, analytics, subscription or journal upload service.

## Information stored on your device

When you write or record a journal entry, Aks stores its text, title, date, tags and optional original audio in the app's private internal storage. Journal data and recordings are encrypted before they are written. The local encryption key is held by Android Keystore. Aks does not request contacts, location, photos, camera or phone-call permissions.

## Microphone and speech

The microphone is used only when you choose Record or Speak to write. Phone dictation uses Android's on-device speech recogniser, when available. Aks explicitly asks Android for the on-device recogniser and does not silently fall back to cloud recognition. The optional Shruti Hindi/English/Hinglish model runs locally after installation.

When you choose to install Shruti, Aks downloads the model file over HTTPS from Hugging Face and verifies its SHA-256 hash. The hosting service may receive the IP address and ordinary network metadata involved in the download. Aks does not send journal entries, audio or transcripts to Hugging Face. The model is not downloaded until you request it.

Text-to-speech uses only installed voices that report no network connection requirement. If no suitable offline voice exists, Aks explains that rather than silently selecting an online voice.

## Backups and exports

PDF, DOCX and TXT exports are readable documents. Android asks you to select the location. Once saved, those files are outside Aks's encrypted private storage and are controlled by the destination you chose.

The complete `.aksjournal` backup includes journal data, settings and original audio. It is encrypted with a password you choose. Aks does not store that password and cannot recover it. Keep the password and backup file safe.

## Retention and deletion

Your entries remain on the device until you delete them or uninstall the app. You can delete one entry, remove an attached recording or delete all journal data in Settings. Aks disables Android automatic app backup. Deletion cannot erase copies that you exported or backed up elsewhere, and flash-storage forensic erasure cannot be guaranteed.

## Third-party components

Aks uses Android system speech recognition, text-to-speech, biometrics and document-picker services. These are supplied by the installed device provider. Aks requests offline speech/voice capabilities where supported. Aks also includes AndroidX platform libraries and the optional open-source Shruti WebAssembly engine/model. There are no analytics, advertising, crash-reporting, attribution, payment, cloud-AI or user-tracking SDKs.

## Children

Aks does not operate an account or collect children's information on a server. It is a personal-use journaling tool, not a child-directed service. A parent or guardian should supervise device use where appropriate.

## Changes and contact

This policy describes the personal sideload build. It may change if the app's architecture changes. There is no online account or support inbox in this build; do not send journal data to anyone for troubleshooting.
