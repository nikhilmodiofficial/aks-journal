# Aks contrast report

Calculated from the production CSS token pairs using the WCAG relative-luminance formula. These are text pairs, not a claim of full accessibility certification.

| Pair | Contrast | Result |
|---|---:|---|
| Body ink `#282B4A` on vanilla `#EEEEDA` | 11.65:1 | AA / AAA |
| Secondary ink `#41445F` on surface `#F7F6E9` | 8.71:1 | AA / AAA |
| Muted `#5B5D76` on vanilla | 5.46:1 | AA |
| Tertiary `#66677C` on vanilla | 4.71:1 | AA |
| Vanilla button label on indigo button | 11.65:1 | AA / AAA |
| Danger `#9B4B40` on danger surface `#F1E3DC` | 4.82:1 | AA |
| Dark-mode vanilla ink on `#20223A` | 13.23:1 | AA / AAA |
| Dark-mode muted `#C5C4D5` on `#20223A` | 9.05:1 | AA / AAA |

The muted accent is not used for long paragraphs. Thin border pairs are treated as decorative separators; interactive boundaries use the stronger line token and must be visually checked on-device.
