# Aks security notes

Aks is an accountless, single-device Android application. Its main security choice is to remove server-side attack surfaces instead of recreating them locally.

## Implemented controls

- **Local data at rest:** journal store and audio are encrypted with AES-256-GCM. The local key is generated and retained by Android Keystore; it is not exported by Aks.
- **Portable backup:** a separate AES-256-GCM envelope with a random salt/IV and PBKDF2-HMAC-SHA256 (310,000 iterations). The backup password is not stored. Restore verifies the GCM authentication tag before it parses/merges the archive.
- **Private storage:** entries and audio reside in app-private internal storage. Android automatic backup is disabled. Audio export is user-initiated.
- **WebView boundary:** only bundled `https://appassets.androidplatform.net/assets/…` content is allowed in the bridge-enabled WebView. External navigation/resources are blocked. The optional model route is local and GET-only.
- **Web protections:** restrictive Content Security Policy, no inline script/style, no `eval`, no DOM storage, no file/content access, no mixed content, no popups, no cleartext HTTP. The model route returns `nosniff` and `no-store` headers.
- **Native bridge:** methods accept bounded input, validate identifiers and formats, use fixed file paths derived from validated IDs, and do not accept arbitrary URLs or file paths. Displayed journal content is inserted as text, not HTML.
- **Backup import:** user selects a file with Android Storage Access Framework. Archive entries are allow-listed, audio names are regex-validated, size/count limits apply, and the archive is never extracted to arbitrary filesystem paths.
- **Model integrity:** optional Shruti model has a fixed expected byte count and SHA-256. The bundled runtime is pinned to a commit and checked against Git blob hashes during build.
- **Network:** cleartext is disabled. The only outbound request initiated by Aks is an explicit download of the optional model from a fixed HTTPS URL.
- **Platform controls:** optional Android biometric/device-credential lock, screenshot/recent-app privacy flag, scoped microphone permission, scoped notifications permission, immutable PendingIntents and non-exported broadcast receivers.
- **Production hygiene:** WebView debugging is disabled for all variants, including the sideload test build. No source maps, user analytics, crash SDK, advertising SDK, tokens or credentials are included. GitHub Actions are pinned to commit SHAs; Dependabot version updates and Gradle dependency-graph submission are configured.

## Checklist mapping

| Requested control | Status | Reason / implementation |
|---|---|---|
| SQL injection / parameterised queries | Not applicable | No SQL engine or query interface exists. |
| XSS | Mitigated | No `innerHTML` or dynamic HTML insertion; user content is rendered with text nodes; restrictive CSP. |
| CSRF | Not applicable | No web server, cookies, sessions or state-changing HTTP endpoints. |
| File upload validation | Mitigated | No public upload form. Restore is selected by the user through SAF and validates encryption, archive entries, names, sizes and audio headers. |
| BOLA / IDOR | Not applicable as a remote class | No users, tenants or remote object endpoints. Native methods validate IDs and only access the current app's private vault. |
| Rate limiting | Not applicable as an abuse endpoint | No public API/forms. Input sizes, archive sizes, audio duration and item counts are bounded. |
| JWT secrets | Not applicable | No JWT or server authentication. |
| Server-side API keys | Not applicable | No API server or third-party API key. |
| Password hashing | Not applicable for app login | No app account/password. Backup password uses PBKDF2-HMAC-SHA256 to derive an encryption key. |
| MFA | Not applicable | No remote identity account. Local protection uses Android biometric or device credential; this is not represented as MFA. |
| CORS | Not applicable | No remote web API. WebView resources are same-origin and external resources are blocked by CSP and the native client. |
| Auth token in local storage | Mitigated by design | No tokens, browser storage or DOM storage. |
| Server-side permission enforcement / RLS | Not applicable | No server or database. All data is in one Android app-private vault. |
| Webhook signatures | Not applicable | No webhooks. |
| SSRF | Mitigated by design | No user-controlled URL fetch. The only network destination is a fixed HTTPS model-download URL; the model hash is verified. |
| Exposed source maps | Mitigated | No source maps are generated or packaged. |
| Default credentials | Not applicable | No accounts or default credentials. |
| Sensitive data in logs | Mitigated | The app does not log journal content, transcripts, titles or audio. No analytics/logging SDK. |
| Vulnerable dependencies | Partially automated | Gradle/plugin versions are pinned; action references are pinned to reviewed commit SHAs; Dependabot weekly version updates and Gradle dependency-graph submission are configured. |
| HTTPS everywhere | Implemented for network | Cleartext disabled; optional model download uses HTTPS. The primary UI is Android's local HTTPS app-assets origin. |
| Input sanitisation | Implemented | Length bounds, ID validation, tag limits, supported format checks, backup schema and ZIP allow-list. DOCX text is XML-escaped and invalid XML control characters are removed. |
| Private storage buckets | Not applicable | No cloud object storage. Local app-private files are used. |
| Admin pages / admin actions | Not applicable | No admin role, admin screen or remote operator. |
| Security headers | Implemented where applicable | CSP meta policy, `nosniff`, `no-store` on model response, cleartext prohibition and WebView hardening. There is no public HTTP server to emit server headers. |
| CAPTCHA | Not applicable | No public form or sign-up endpoint. |
| Unsubscribe / cookie consent / refund policy | Not applicable | No email, cookies, marketing, paid plan, purchase or refunds. |
| Data deletion | Implemented | Individual entry deletion and delete-all action remove the encrypted journal record and associated audio file. |
| Privacy policy and terms | Included in app and source docs | Local-first data handling and limitations are disclosed. |
| App lock | Implemented as optional platform control | Android BiometricPrompt with strong biometrics or device credential. |
| Audit third-party SDKs | Implemented by minimisation | No analytics, crash reporting, ads, attribution, payments or cloud AI SDKs. AndroidX libraries and Shruti runtime are enumerated in the dependency and licence notes. |

## Verification status

- Static source audit and declared colour-contrast checks run locally and pass.
- Android Gradle build, Android Lint, APK signature verification, dependency vulnerability scan, dynamic analysis and physical-device testing have **not** yet run.
- Gradle 8.13 was found to have outstanding high-rated security advisories; the build has been upgraded to Gradle 8.14.6, whose release notes list fixes for these issues.
- The CI workflow now submits its resolved Gradle dependency graph. Enable GitHub Dependency Graph and Dependabot security updates in repository settings after creating the private repository, then review alerts and update PRs. Dependency-graph submission has not yet run because no Aks repository exists.

## Important limitations

- Android Keystore hardware backing varies by device. Aks relies on the Android Keystore contract but does not claim that every Moto G54 firmware stores the key in a discrete secure element.
- Ordinary document exports are not encrypted. The app warns the user and leaves destination choice to Android's file picker.
- The app lock is a local privacy gate, not a substitute for device encryption or a secure device PIN.
- Deleting files cannot guarantee forensic erasure from flash storage or external exports/backups.
- The model host sees a normal download request when the optional model is installed. Journal data is never uploaded by Aks.
- This is a personal sideload build, not a third-party security certification. Run Android Lint and review current dependency advisories before distributing it to other people.
