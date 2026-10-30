# Build and delivery record

## Release target

Personal sideload debug APK for Motorola Moto G54 5G. No Play Store submission or production service.

## Reproducible build

A GitHub Actions workflow is included under `.github/workflows/aks-journal-apk.yml`. It runs the source audit, JavaScript syntax checks, Android Lint and `assembleDebug`, then publishes the APK as a short-retention build artifact. Gradle and Android SDK dependencies are resolved by the build runner.

## Checks that must be green

- `python3 scripts/audit.py`
- `node --check app/src/main/assets/www/app.js`
- `node --check app/src/main/assets/www/shruti-worker.js`
- `gradle :app:lintDebug :app:assembleDebug`

## Device acceptance

The APK must still be smoke-tested on a physical Moto G54. The build runner cannot prove the installed speech provider, audio codec, biometric experience or notification scheduling on that phone.

## Signing

The test APK is a debug-signed sideload build. It is not a Play Store release-signed artifact. A public release requires an owner-managed signing key, store/privacy review and a fresh security/dependency review. Never commit signing credentials to this repository.
