# Contributing to AKS

Thank you for helping make private, offline-first journaling better for everyone.

## Non-Negotiable Privacy Invariants

Every pull request must uphold these core guarantees (enforced automatically by CI):

1. **Zero network access:** Never request `INTERNET`, `ACCESS_NETWORK_STATE`, or `ACCESS_WIFI_STATE`, and never add HTTP clients, analytics, telemetry, crash reporters, or cloud SDKs.
2. **Zero logging of user data:** Never call `android.util.Log.*`, `println`, or `printStackTrace` in `app/src/main`. Journal content and transcripts must never reach `logcat`.
3. **Zero runtime downloads:** Any ML model or binary asset must be pinned by commit + checksum and bundled at build time.
4. **No WebView JS bridges or cleartext URLs:** Enforced by `scripts/check.py` and `.semgrep.yml`.
5. **Accessible contrast:** Color palette changes must maintain ≥ 4.5:1 WCAG contrast (checked in `scripts/check.py`).

## Development Setup

- **JDK 17** (Eclipse Temurin)
- **Android SDK 36**, **NDK 27.2.12479018**, **CMake 3.22.1**
- **Rust stable** with `aarch64-linux-android` (and `x86_64-linux-android` for emulator debug builds)
- **Gradle 8.14.6**
- **Python 3** (for `scripts/check.py`) and optionally `semgrep`

## Running Checks Before Opening a PR

```bash
# 1. Static privacy & security guardrails
python3 scripts/check.py

# 2. Semgrep security rules
semgrep scan --error --metrics=off \
  --config p/kotlin --config p/java --config p/secrets --config p/github-actions \
  --config .semgrep.yml app/src .github

# 3. Unit tests & Android Lint
gradle :app:testDebugUnitTest :app:lintRelease
```

## Pull Request Guidelines

- Keep PRs focused and well-scoped; explain **why** the change is needed, not just what changed.
- Add or update unit tests in `app/src/test/` for any pure logic changes (search, encryption, backup codec, speech merging, cleanup).
- For UI changes, check both light and dark themes and avoid regressions in TalkBack content descriptions.
- By contributing, you agree that your contributions will be licensed under the project's **GPL-3.0-or-later** license (see [LICENSE](LICENSE)).
