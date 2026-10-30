# Backend review — intentionally not built

Aks is a one-person, one-device personal journal. No remote backend is required to achieve the user's stated goals. A hosted API would create more attack surface, operational cost and privacy disclosures without delivering a required feature.

- No REST/GraphQL endpoints or server actions.
- No SQL or hosted database; therefore no SQL injection or RLS policy to misconfigure.
- No session cookies, JWTs, API keys, password accounts, CSRF or CORS boundary.
- No file upload service; backup import is a user-selected local SAF file and is validated before merge.
- No webhook receiver, SSRF-capable URL input, admin route, public form or CAPTCHA requirement.
- No payment, email, subscription or user-generated public content.

The only network action initiated by the app is an explicit fixed-URL HTTPS download of the optional Shruti model. The model is size- and SHA-256-verified. Journal entries, audio and transcripts do not leave the device through Aks.
