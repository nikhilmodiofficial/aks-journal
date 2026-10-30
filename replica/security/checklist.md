# Security checklist and verification status

This is a design/source review, not a penetration test or security certification. **No APK has yet been compiled or tested on the Moto G54.**

| Requested control | Current implementation / status | Remaining verification or applicability |
|---|---|---|
| SQL injection / parameterised queries | No SQL database or query interface. Journal data uses bounded JSON files. | Not applicable unless SQLite/server queries are introduced. |
| XSS | Bundled UI uses DOM nodes and `textContent`; source audit rejects common HTML/script sinks; restrictive CSP. | Manual taint review and runtime WebView test still required. |
| CSRF | No server routes, cookies, sessions or state-changing HTTP endpoints. | Not applicable to this local-only architecture. |
| File upload validation | No public uploads. Restore uses Android SAF and validates encrypted magic/version, GCM authentication, ZIP entry allow-list, file names, count, expanded size and audio signature. | Fuzz malformed and oversized backups on device. |
| BOLA / IDOR | No multi-user or remote object API. Native bridge validates entry IDs and looks up entries in the one local vault. | Re-test native bridge calls and restore collision behavior. |
| Rate limiting | No public network endpoint to rate-limit; methods have input and size bounds. | No time-based per-method throttling currently exists. Add only if a real abuse surface is introduced. |
| JWT secrets / server API keys | No JWT, API server or server-held secret. | Not applicable. |
| Password storage / hashing | No app login or stored account password. Portable backups derive AES-256-GCM keys with PBKDF2-HMAC-SHA256 (310,000 rounds); password is not stored. | Raise minimum passphrase strength and test compatibility/performance. |
| MFA | No remote identity account. Optional Android BiometricPrompt with strong biometric or device credential. | This is a local app lock, **not multi-factor authentication**. |
| CORS / RLS / server-side permissions | No remote API, SQL database or cloud storage. WebView assets are local-origin only; native layer performs data validation. | Not applicable unless sync/backend is added. |
| Webhook signatures | No webhook receiver. | Not applicable. |
| SSRF | No user-supplied URL fetching. Optional model URL is fixed HTTPS and redirects are restricted to Hugging Face/Xet domains; file size and SHA-256 are checked. | Verify redirects and model-host behaviour in CI/device test. |
| Source maps / debug mode | No source-map files; WebView debugging explicitly disabled. | Verify release packaging after build. |
| Default credentials | No accounts or default credentials. | Not applicable. |
| Sensitive data in logs | No journal logging, analytics or crash-reporting SDK found in shipped source. | Review logcat during real-device tests and future dependencies. |
| Vulnerable dependencies | Gradle versions pinned; Dependabot weekly for Gradle and GitHub Actions; Android Lint in CI. | Dependency versions are **not yet built/scanned in CI**. Enable GitHub dependency graph/security updates and add an advisory scanner once repo exists. |
| HTTPS / security headers | Cleartext disabled; app assets use Android's HTTPS asset origin; CSP meta policy; model response sets `no-store` and `nosniff`. | No HTTP server exists, so conventional server headers are not applicable. Confirm WebView effective policy. |
| Private storage | Journal and recordings stored in app-private internal files; AES-GCM encrypted with Android Keystore key; OS app backup disabled. | Rooted-device/forensic threat is not fully mitigated. |
| Data deletion | Delete-entry and delete-all remove journal records and linked audio. | Flash-storage forensic erasure cannot be guaranteed; there is no cloud deletion portal. |
| Privacy policy / terms | `PRIVACY_POLICY.md` and `TERMS_OF_USE.md` are included. | Legal review needed before public/commercial distribution. |
| Refund / cookie / consent / unsubscribe | No commerce, cookies, public forms or email. | Not applicable to this personal build; re-review if any are added. |
| Age consent | Not child-directed; no server-side child profile. | No age gate/guardian consent flow. Reassess before distribution to children or collecting children's data. |
| Third-party SDK audit | AndroidX WebKit/Core/Biometric; optional Shruti engine. No ads, analytics, attribution, payments or cloud-AI SDK. | Re-audit every dependency update and confirm Android system speech/TTS providers' device settings. |
| Accessibility | Declared text pairs pass WCAG AA contrast calculations; focus-visible, reduced-motion and semantics are present. | TalkBack, font scaling, colour inversion and touch-target checks must run on handset. |
| App signing / update integrity | Debug APK will be signed by Android build tools when CI succeeds. | No stable personal release keystore configured; verify APK signature and checksum in CI. |
| Security tests | Static source audit exists. | No SAST/SCA/DAST, fuzzing, independent review or physical-device penetration test completed. |

## Explicitly not claimed

Aks is not yet security-certified, penetration-tested or production-hardened. This checklist describes the current architecture and visible source controls; it does not claim every requested item has been implemented. Any backend, sync, payments, public uploads, accounts or multi-user features would materially change this assessment.
