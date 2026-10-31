# Aks privacy policy

Last updated: 31 October 2026

Aks is a personal journal for Android that works offline. It has no account, cloud sync, analytics, advertising, crash reporting, subscription or upload service.

## What is stored, and where

Entries (title, text, date, mood, tags) are kept in an encrypted SQLCipher database. Voice recordings are kept as AES-256-GCM encrypted files. Both live in Aks's private app storage. The keys are protected by Android Keystore and never leave the phone. Android cloud backup and device-to-device transfer are switched off for Aks.

## Microphone and speech

The microphone is used only while the recording screen is open. Speak-to-text uses the phone's on-device recogniser when the phone has one; Aks never falls back to an online recogniser. Converting voice notes to text uses the optional offline speech pack (Shruti), which runs inside Aks.

## The one network request

Only if you tap Install for the offline speech pack, Aks downloads one 29.5 MB file over HTTPS from Hugging Face and verifies its size and SHA-256 fingerprint. Hugging Face may see your IP address as with any download. No journal content is ever sent.

## Reading aloud

Aks uses only text-to-speech voices installed on your phone that need no internet.

## Exports and backups

Exports (PDF, Word, text, audio) are ordinary files written where you choose and are not encrypted. Backups are encrypted with a password you choose (AES-256-GCM, key derived with PBKDF2-HMAC-SHA256, 600,000 rounds). Aks does not store the password and cannot recover it.

## Deleting

You can delete one entry, one recording, or everything from Settings. Deleted data cannot be recovered without a backup.

## Children

Aks does not collect data from anyone, including children. Nothing is transmitted to the developer.

## Not applicable

Aks has no cookies, website, payments, refunds, marketing emails or user accounts, so policies for those do not apply.
