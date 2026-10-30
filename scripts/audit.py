#!/usr/bin/env python3
"""Fast source checks for the Aks Android project. No third-party packages."""
from __future__ import annotations
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ANDROID = "{http://schemas.android.com/apk/res/android}"


def fail(message: str) -> None:
    raise SystemExit(f"FAIL: {message}")


def relative_luminance(hex_color: str) -> float:
    value = hex_color.lstrip("#")
    if not re.fullmatch(r"[0-9a-fA-F]{6}", value):
        fail(f"Invalid colour token: {hex_color}")
    rgb = [int(value[i:i+2], 16) / 255 for i in (0, 2, 4)]
    linear = [channel / 12.92 if channel <= .04045 else ((channel + .055) / 1.055) ** 2.4 for channel in rgb]
    return .2126 * linear[0] + .7152 * linear[1] + .0722 * linear[2]


def contrast(a: str, b: str) -> float:
    high, low = sorted((relative_luminance(a), relative_luminance(b)), reverse=True)
    return (high + .05) / (low + .05)


def main() -> int:
    manifest_path = ROOT / "app/src/main/AndroidManifest.xml"
    manifest = ET.parse(manifest_path).getroot()
    app = manifest.find("application")
    if app is None:
        fail("Manifest has no application element")
    if app.get(ANDROID + "allowBackup") != "false":
        fail("Android auto-backup must remain disabled")
    if app.get(ANDROID + "usesCleartextTraffic") != "false":
        fail("Cleartext traffic must remain disabled")

    permissions = {node.get(ANDROID + "name") for node in manifest.findall("uses-permission")}
    allowed = {
        "android.permission.RECORD_AUDIO",
        "android.permission.INTERNET",  # explicit optional Shruti model download only
        "android.permission.POST_NOTIFICATIONS",
        "android.permission.RECEIVE_BOOT_COMPLETED",
    }
    if permissions != allowed:
        fail(f"Unexpected Android permissions: {sorted(permissions ^ allowed)}")

    actions = {node.get(ANDROID + "name") for node in manifest.findall("queries/intent/action")}
    if not {"android.intent.action.TTS_SERVICE", "android.speech.RecognitionService"}.issubset(actions):
        fail("TTS and on-device speech recognition package visibility queries are required")

    web = ROOT / "app/src/main/assets/www"
    html = (web / "index.html").read_text(encoding="utf-8")
    js = (web / "app.js").read_text(encoding="utf-8")
    css = (web / "styles.css").read_text(encoding="utf-8")
    worker = (web / "shruti-worker.js").read_text(encoding="utf-8")

    ids = set(re.findall(r'\bid=["\']([^"\']+)["\']', html))
    referenced = set(re.findall(r"\$\(['\"]([^'\"]+)['\"]\)", js))
    missing = sorted(referenced - ids)
    if missing:
        fail(f"JavaScript refers to missing HTML IDs: {missing}")
    if len(ids) != len(re.findall(r'\bid=["\']([^"\']+)["\']', html)):
        fail("HTML contains duplicate IDs")

    unsafe_js = [r"\.innerHTML\s*=", r"\.outerHTML\s*=", r"\beval\s*\(", r"new\s+Function\s*\(", r"\blocalStorage\b", r"\bsessionStorage\b"]
    for pattern in unsafe_js:
        if re.search(pattern, js):
            fail(f"Unsafe or unnecessary browser API found in app.js: {pattern}")

    csp = re.search(r"http-equiv=\"Content-Security-Policy\"\s+content=\"([^\"]+)\"", html)
    if not csp:
        fail("A Content Security Policy is required")
    policy = csp.group(1)
    for directive in ("default-src 'self'", "object-src 'none'", "frame-src 'none'", "base-uri 'none'", "form-action 'none'", "connect-src 'self'"):
        if directive not in policy:
            fail(f"CSP missing directive: {directive}")
    native = (ROOT / "app/src/main/java/app/aks/journal/MainActivity.kt").read_text(encoding="utf-8")
    vault = (ROOT / "app/src/main/java/app/aks/journal/EncryptedVault.kt").read_text(encoding="utf-8")
    if "https://huggingface.co" not in native:
        fail("Expected fixed HTTPS model host is missing")
    required_webview_controls = (
        "WebView.setWebContentsDebuggingEnabled(false)",
        "allowFileAccess = false",
        "allowContentAccess = false",
        "MIXED_CONTENT_NEVER_ALLOW",
        "createOnDeviceSpeechRecognizer",
    )
    for control in required_webview_controls:
        if control not in native:
            fail(f"Missing native WebView/speech security control: {control}")
    required_crypto_controls = (
        'Cipher.getInstance("AES/GCM/NoPadding")',
        'SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")',
        'KeyStore.getInstance("AndroidKeyStore")',
        'MAX_BACKUP_BYTES',
        'MAX_ENTRY_COUNT',
    )
    for control in required_crypto_controls:
        if control not in vault:
            fail(f"Missing encrypted-storage/restore control: {control}")
    if "innerHTML" in js or "eval(" in worker:
        fail("Unsafe DOM/script evaluation detected")
    if re.search(r"\b(?:Log\.[dievw]|println\()", native):
        fail("Remove direct Android logging calls from the private journal code")
    if re.search(r"console\.(?:log|debug|info)\s*\(", js):
        fail("Remove browser console logging from shipped journal UI")

    if "@media (prefers-reduced-motion: reduce)" not in css:
        fail("Reduced-motion support is required")
    if ":focus-visible" not in css:
        fail("Visible keyboard focus is required")
    if "--paper: #EEEEDA" not in css or "--ink: #282B4A" not in css:
        fail("The Aks indigo / vanilla design tokens were changed unexpectedly")

    tokens = {
        "body copy on paper": ("#282B4A", "#EEEEDA"),
        "secondary copy on surface": ("#41445F", "#F7F6E9"),
        "muted copy on paper": ("#5B5D76", "#EEEEDA"),
        "tertiary copy on paper": ("#66677C", "#EEEEDA"),
        "primary button label": ("#EEEEDA", "#282B4A"),
        "danger copy on danger surface": ("#9B4B40", "#F1E3DC"),
        "dark body copy": ("#EEEEDA", "#20223A"),
        "dark muted copy": ("#C5C4D5", "#20223A"),
    }
    ratios = {name: contrast(*pair) for name, pair in tokens.items()}
    weak = {name: round(value, 2) for name, value in ratios.items() if value < 4.5}
    if weak:
        fail(f"Text contrast below WCAG AA: {weak}")

    forbidden_assets = list(web.rglob("*.map"))
    if forbidden_assets:
        fail(f"Source maps must not be packaged: {[str(p) for p in forbidden_assets]}")

    print("Aks source audit passed")
    print(f"- {len(ids)} unique UI IDs; all JS ID references resolve")
    print(f"- Permissions: {', '.join(sorted(p.rsplit('.', 1)[-1] for p in permissions))}")
    print("- CSP, WebView boundaries, reduced-motion, focus and source-map checks passed")
    print("- WCAG AA text pairs: " + ", ".join(f"{key} {value:.2f}:1" for key, value in ratios.items()))
    return 0


if __name__ == "__main__":
    sys.exit(main())
