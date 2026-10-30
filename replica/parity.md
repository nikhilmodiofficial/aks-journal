# Aks feature parity and scope report

This is a functional comparison, not a pixel clone. Aks uses original design, copy, icon and code.

- Core journal, quick capture, voice recording, entry browse, local search and export/backup are implemented in source.
- Android speech recognition is explicitly on-device; availability and language packs need a Moto G54 test.
- Shruti provides an optional Hindi/English/Hinglish local fallback after an explicit model download.
- Ask returns local matching passages only. It is not a free-form LLM chat; this is deliberate for the first personal release.
- Cloud AI commentary, AI personas, mood inference, cross-device sync and desktop app are not part of this build.

Parity score is not presented as a percentage because several reference-app features have different trust/network assumptions and the competitor review sample is too small. Must-have feature states and device QA are listed in `features.csv` and `test-plan.md`.
