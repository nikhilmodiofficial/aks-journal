# Aks bug register

## Fixed during source review

| ID | Severity | Issue | Fix |
|---|---|---|---|
| A-01 | S2 | Android package visibility omitted the speech-recognition service query | Added `android.speech.RecognitionService` query to the manifest |
| A-02 | S2 | WebView's resource interceptor accepted non-GET methods | Reject all non-GET resource requests |
| A-03 | S2 | WebView debugging was enabled in a debug/test APK | Disabled WebView debugging for all build variants |
| A-04 | S2 | Encrypted local file write/restore paths retained some short-lived plaintext buffers | Added bounded buffers and explicit best-effort zeroing; audio and journal writes use AtomicFile |
| A-05 | S2 | Backup restore accepted unknown directory entries and duplicate audio IDs | Added strict directory allow-list, duplicate checks, entry-count bounds and orphan-audio cleanup |
| A-06 | S3 | Tags were persisted but had no simple edit/search control | Added optional comma-separated editor field and tag display/search |

## Still to check on hardware

| ID | Severity | Check | Evidence needed |
|---|---|---|---|
| A-07 | S1 if reproduced | Verify Android Keystore key and app lock lifecycle on Moto G54 firmware | Device test D01–D14 |
| A-08 | S2 | Confirm the Moto G54 has on-device Hindi and English recogniser models | Device test D07–D09 |
| A-09 | S2 | Confirm WebView recording MIME codec and long-audio stability | Device test D05 and D10 |
| A-10 | S2 | Validate backup memory/restore time using a representative real journal | Device test D17–D19 |
| A-11 | S3 | Confirm PDF/DOCX rendering in Android document readers | Device test D15–D16 |

No unresolved physical-device issue is labelled fixed without reproducing the test on a Moto G54.
