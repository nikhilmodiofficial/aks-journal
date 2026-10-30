#!/usr/bin/env python3
"""WCAG text-pair checker for Aks design tokens; standard library only."""
import json
import sys
from pathlib import Path

p = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).with_name("tokens.json")
data = json.loads(p.read_text(encoding="utf-8"))

def lum(value):
    rgb = [int(value.lstrip("#")[i:i + 2], 16) / 255 for i in (0, 2, 4)]
    linear = [v / 12.92 if v <= .04045 else ((v + .055) / 1.055) ** 2.4 for v in rgb]
    return .2126 * linear[0] + .7152 * linear[1] + .0722 * linear[2]

def ratio(fg, bg):
    hi, lo = sorted((lum(fg), lum(bg)), reverse=True)
    return (hi + .05) / (lo + .05)

pairs = data.get("pairs", [])
if not pairs:
    raise SystemExit("No contrast pairs defined in tokens.json")
failed = []
for pair in pairs:
    value = ratio(pair["foreground"], pair["background"])
    minimum = float(pair.get("minimum", 4.5))
    print(f"{pair['name']}: {value:.2f}:1 (min {minimum:.1f}:1)")
    if value < minimum:
        failed.append(pair["name"])
if failed:
    raise SystemExit("Contrast failures: " + ", ".join(failed))
print("All declared text pairs pass.")
