#!/usr/bin/env python3
"""Search shipped app source for competitor names/URLs; exclude research docs."""
from pathlib import Path
import sys
root = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).parents[2] / "app"
needles = ["reflectr.ai", "dearlyjournal.com", "Reflectr", "Dearly"]
hits = []
for path in root.rglob("*"):
    if not path.is_file() or path.suffix.lower() in {".png", ".jpg", ".webp", ".wasm", ".cact", ".jar", ".apk"}:
        continue
    try: content = path.read_text(encoding="utf-8")
    except (UnicodeDecodeError, OSError): continue
    for needle in needles:
        if needle.casefold() in content.casefold(): hits.append((path, needle))
if hits:
    for path, needle in hits: print(f"{path}: {needle}")
    raise SystemExit(1)
print("Brand sweep clean: no competitor name/domain in shipped app source.")
