# AKS privacy policy

Last updated: 31 October 2026

AKS is a personal journal for Android that works offline. It has no account, cloud sync, analytics, advertising, crash reporting, subscription or upload service.

## What is stored, and where

Entries (title, text, date, mood, tags) are kept in an encrypted SQLCipher database. Voice recordings are kept as AES-256-GCM encrypted files. Both live in AKS's private app storage. The keys are protected by Android Keystore and never leave the phone. Android cloud backup and device-to-device transfer are switched off for AKS.

## Microphone and speech

The microphone is used only while the recording screen is open. Speak-to-text uses the phone's on-device recogniser when the phone has one; AKS never falls back to an online recogniser. Converting voice notes to text uses the Shruti speech engine, which is built into AKS.

## No internet access

AKS does not have Android's internet permission. It cannot send or receive anything over the network, and it never downloads anything. Everything it uses, including its speech and search models, is inside the app.

## Search, related entries and snapshot

Searching by meaning uses a small model inside AKS that turns passages of your entries into numbers. Those numbers are stored in the same encrypted database as your entries and are deleted with them. Your writing snapshot is worked out on the phone each time you open it. AKS records nothing about how you use it.

## Sharing

If you share or copy an entry, its title and text go to the app you choose or to the clipboard. From there, that app's privacy rules apply. AKS never shares anything by itself.

## Reminders

The daily reminder stores only the time you chose and the date of your latest entry, so it can stay quiet on days you have written. Its notification never contains anything you wrote.

## Reading aloud

AKS uses only text-to-speech voices installed on your phone that need no internet.

## Exports and backups

Exports (PDF, Word, text, audio) are ordinary files written where you choose and are not encrypted. Backups are encrypted with a password you choose (AES-256-GCM, key derived with PBKDF2-HMAC-SHA256, 600,000 rounds). AKS does not store the password and cannot recover it.

## Deleting

You can delete one entry, one recording, or everything from Settings. Deleted data cannot be recovered without a backup.

## Children

AKS does not collect data from anyone, including children. Nothing is transmitted to the developer.

## Not applicable

AKS has no cookies, website, payments, refunds, marketing emails or user accounts, so policies for those do not apply.
