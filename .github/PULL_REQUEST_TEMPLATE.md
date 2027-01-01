## Summary

<!-- Describe what this PR changes and why. -->

## Privacy & Quality Checklist

- [ ] No `INTERNET`, `ACCESS_NETWORK_STATE`, or `ACCESS_WIFI_STATE` permissions or networking imports added
- [ ] No `Log.*`, `println`, or `printStackTrace` calls in `app/src/main`
- [ ] `python3 scripts/check.py` passes
- [ ] Semgrep passes with zero errors
- [ ] Unit tests (`:app:testDebugUnitTest`) and lint (`:app:lintRelease`) pass
- [ ] UI changes checked in both light and dark themes (if applicable)
