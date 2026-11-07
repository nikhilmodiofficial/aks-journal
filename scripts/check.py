#!/usr/bin/env python3
"""Fast static guardrails run in CI before the Android build. Standard library only."""
import pathlib, re, sys

root = pathlib.Path(__file__).resolve().parent.parent
src = root / "app/src/main"
kotlin = "\n".join(p.read_text() for p in src.rglob("*.kt"))
manifest = (src / "AndroidManifest.xml").read_text()
problems = []

def need(ok, why):
    if not ok: problems.append(why)

need("addJavascriptInterface" not in kotlin, "No JavaScript bridge into the app (use the origin-restricted message channel).")
need("setWebContentsDebuggingEnabled(true)" not in kotlin, "WebView debugging must stay off.")
need(not re.search(r"Log\.[ewdiv]\(", kotlin), "No android.util.Log calls: journal text must never reach logcat.")
need(not re.search(r"http://(?!schemas\.)", kotlin + manifest), "No cleartext http:// URLs (XML namespaces excepted).")
need('android:allowBackup="false"' in manifest, "Android cloud backup must be off.")
nsc = (src / "res/xml/network_security_config.xml").read_text()
need('cleartextTrafficPermitted="false"' in nsc and "networkSecurityConfig" in manifest, "Cleartext traffic must be off (network security config).")
# The promise: AKS cannot reach the network. No permission, and no networking code to use one.
need(re.search(r'android\.permission\.INTERNET"\s+tools:node="remove"', manifest), "INTERNET must be removed from the manifest (tools:node=\"remove\").")
need(not re.search(r'<uses-permission[^>]*INTERNET"\s*/>', manifest), "AKS must never request the INTERNET permission.")
for pattern, what in [(r"import java\.net\.(URL|HttpURLConnection|Socket|InetAddress)", "java.net networking"),
                      (r"import (okhttp3|retrofit2|io\.ktor|com\.android\.volley)", "an HTTP library"),
                      (r"import com\.google\.firebase", "Firebase"), (r"openConnection\(", "URL connections")]:
    need(not re.search(pattern, kotlin), f"No {what} in app code: AKS has no internet access.")
need("tileToken" in kotlin, "External intents must not be able to start a recording.")
exported = re.findall(r'<(activity|service|receiver)[^>]*android:exported="true"[^>]*android:name="([^"]+)"|<(?:activity|service|receiver)[^>]*android:name="([^"]+)"[^>]*android:exported="true"', manifest)
names = {n for t in exported for n in t[1:] if n}
need(names <= {".MainActivity", ".RecordTileService"}, f"Unexpected exported components: {sorted(names)}")
need("BIND_QUICK_SETTINGS_TILE" in manifest, "The tile service must be protected by its system permission.")

def lum(h):
    c = [int(h[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    c = [x / 12.92 if x <= .03928 else ((x + .055) / 1.055) ** 2.4 for x in c]
    return .2126 * c[0] + .7152 * c[1] + .0722 * c[2]
def ratio(a, b):
    a, b = lum(a), lum(b)
    return (max(a, b) + .05) / (min(a, b) + .05)
for fg, bg in [("161A18", "EEF0ED"), ("565E59", "EEF0ED"), ("565E59", "F6F7F5"), ("F6F7F5", "34443D"),
               ("E6E8E4", "121514"), ("9CA39E", "121514"), ("9CA39E", "1A1E1C"), ("121514", "C5CCC7")]:
    need(ratio(fg, bg) >= 4.5, f"Contrast {fg} on {bg} is {ratio(fg, bg):.2f}:1 (< 4.5)")

theme = (src / "java/app/aks/journal/ui/Theme.kt").read_text()
for colour in ("EEF0ED", "161A18", "565E59", "34443D", "121514", "E6E8E4", "9CA39E", "C5CCC7"):
    need(colour in theme, f"Theme no longer uses checked colour #{colour}; update scripts/check.py with the new pair.")

if problems:
    print("\n".join("FAIL: " + p for p in problems)); sys.exit(1)
print("All static checks passed.")
