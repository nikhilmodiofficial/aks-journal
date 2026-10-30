# Aks component contract

## Buttons

- Primary: solid midnight indigo, vanilla label, minimum 48dp height.
- Secondary: transparent surface with a visible outline.
- Destructive: muted red; confirm before irreversible deletion.
- Icon-only: 48dp hit area and an accessible name.
- States: normal, pressed, focus-visible, disabled, loading, unavailable/error.

## Inputs

- Body/editor: large readable serif, 16px+ equivalent, no tiny controls.
- Title: optional, 30px reading face.
- Tags: one comma-separated optional field, capped to 20 tags/40 chars each.
- Search: local-only and debounced only if necessary; no query leaves the device.
- Reminder inputs: daily/weekly/biweekly, weekday when relevant, time.
- All fields have programmatic labels and clear focus states.

## Journal row and detail

- Chronological list; date, title and a short excerpt.
- Audio indicator shown only when a recording exists.
- Per-entry export remains reachable without opening a settings maze.
- Entry detail includes text, optional tags and original audio playback.

## Dialogs and feedback

- Export format dialog and destructive confirmation dialog.
- Notification only reminds; the user chooses the export and save destination.
- Short toasts/status text; no urgency, streak pressure or manipulative prompts.

## Accessibility and resilience

- 48dp minimum interactive targets, semantic labels, visible keyboard focus, native select controls, reduced motion and safe-area padding.
- Long titles and body text wrap; empty and no-results states are explicit.
- Microphone denial does not block text journaling.
- Missing offline language pack does not trigger cloud speech; the UI directs the user to record or install Shruti.
