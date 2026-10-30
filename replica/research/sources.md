# Competitor research log

Read 30 October 2026. Public product documents and store pages only; no accounts, paywall bypass, private API inspection or automated review scraping.

| Product/source | Finding | How Aks responds |
|---|---|---|
| [Reflectr FAQ](https://www.reflectr.ai/faq) | Reflectr offers quick private micro-journaling, tags, mood indicators, daily recaps and AI commentary. Its FAQ says posts are sent to OpenAI for insights and product usage/diagnostic data is collected. Pricing on the FAQ differs from the terms page. | Keep quick capture and tags; omit cloud commentary and analytics. Avoid copying their UX or copy. |
| [Reflectr Google Play](https://play.google.com/store/apps/details?id=net.dailylabs.daily_app) | Public listing advertises micro-journaling, AI personalities, organisation and journal Q&A. Store review excerpt notes desktop availability as a wish. | Keep Android-first scope; no desktop parity claim. |
| [Dearly FAQ](https://dearlyjournal.com/faq/) | Dearly is voice-first; its FAQ says recording remains on device but transcription requires an encrypted network connection. It describes a 10-transcription/day free allowance and Pro export. | Offline transcription, no daily quota and export in the personal app. |
| [Dearly privacy](https://dearlyjournal.com/privacy/) | Describes third-party services involved in transcription/analytics. | No analytics, crash reporting or cloud AI SDK in Aks. |
| [Dearly Android guide](https://dearlyjournal.com/guides/best-voice-journaling-apps-android/) | Product's own comparison highlights voice capture, biometric access and paper-like serif presentation; admits cloud transcription dependency. | Preserve voice-first simplicity and restrained reading surface; keep speech local. |
| [Shruti](https://github.com/udgamlabs/shruti) | Apache-2.0 offline Hindi/English/Hinglish speech recognition model/runtime; published benchmark is on a different 6 GB Android phone, not Moto G54. | Optional local fallback, install on demand, checksum verify. Actual Moto benchmark remains open. |

## Review evidence and limits

Only one individual review quote was captured verbatim from the public Reflectr Play listing. It is not enough to infer a broad complaint trend. The Aks fix plan is therefore grounded mainly in documented product architecture and the user's explicit privacy/offline requirements, not in a fabricated “review consensus”. See `reviews.csv` and `feedback.md`.
