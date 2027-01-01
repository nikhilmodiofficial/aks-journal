# AKS Privacy Policy

Last updated: 1 January 2027

AKS is a private, open-source journal for Android that works 100% offline. It has no account, cloud sync, analytics, advertising, crash reporting, subscription, or remote server.

## What is stored, and where

Entries (title, text, date, mood, tags) are stored in an encrypted SQLCipher database. Voice recordings are stored as AES-256-GCM encrypted files. Both live exclusively in AKS's private app storage. Encryption keys are protected by Android Keystore and never leave your phone. Android cloud backup and device-to-device transfer are disabled for AKS.

## Microphone and speech recognition

The microphone is used only while you actively record a voice note or live speak-to-text entry. All speech recognition runs natively on your phone using the bundled **TinyASR** engine (English, Hindi, Hinglish mode, TinyLID, Silero VAD, and TinyPar). AKS does not use Google Speech Services, ML Kit, or any cloud speech API.

## No internet access

AKS does not hold Android's `INTERNET`, `ACCESS_NETWORK_STATE`, or `ACCESS_WIFI_STATE` permissions. It cannot send or receive anything over the network, and it never downloads models or updates at runtime. Everything it needs ships inside the APK.

## Search, related entries, and snapshot

Searching by meaning uses a small static embedding model (`potion-base-8M`) bundled inside AKS. Passage vectors are stored in the same encrypted SQLCipher database as your entries and are deleted whenever an entry is deleted. Answers are always your own words; nothing is generated. Your writing snapshot is computed locally on demand; AKS records no telemetry about how you use the app.

## Sharing and copying

When you explicitly share or copy an entry, only its title and text go to the app you pick or to the system clipboard (marked sensitive on Android 13+). From there, that app's privacy rules apply. AKS never shares anything on its own.

## Reminders

The daily reminder stores only the time you chose and the date of your latest entry, so it stays quiet on days you have already written. Notifications never show entry text.

## Reading aloud

AKS uses only offline text-to-speech voices already installed on your phone.

## Exports and backups

Document exports (PDF, DOCX, TXT) and exported audio files are saved where you choose and are **not** encrypted. Backups (`.aksbackup`) are encrypted with your password (AES-256-GCM, PBKDF2-HMAC-SHA256 with 600,000 rounds). AKS cannot recover a forgotten backup password.

## Deleting

You can delete a single entry, remove only its audio, or wipe everything in Settings. Deleted data cannot be recovered unless you have a backup.

## Children & Other Policies

AKS collects zero data from anyone, including children. It has no website, cookies, payments, or user accounts.
