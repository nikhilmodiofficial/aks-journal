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
for fg, bg in [("1C1B19", "F4F1EA"), ("5E5A53", "F4F1EA"), ("5E5A53", "FAF8F3"), ("FAF8F3", "6E2B25"),
               ("ECE8DF", "121211"), ("A39E94", "121211"), ("A39E94", "1B1A18"), ("121211", "C4786C")]:
    need(ratio(fg, bg) >= 4.5, f"Contrast {fg} on {bg} is {ratio(fg, bg):.2f}:1 (< 4.5)")

theme = (src / "java/app/aks/journal/ui/Theme.kt").read_text()
for colour in ("F4F1EA", "1C1B19", "5E5A53", "6E2B25", "121211", "ECE8DF", "A39E94", "C4786C"):
    need(colour in theme, f"Theme no longer uses checked colour #{colour}; update scripts/check.py with the new pair.")

if problems:
    print("\n".join("FAIL: " + p for p in problems)); sys.exit(1)
print("All static checks passed.")
