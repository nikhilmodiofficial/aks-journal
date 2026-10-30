#!/usr/bin/env python3
"""Feature parity calculator used in Aks clean-room product review."""
import csv, sys
from pathlib import Path
p = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).parents[1] / "features.csv"
rows = list(csv.DictReader(p.open(encoding="utf-8", newline="")))
weights = {"must": 3, "should": 2, "could": 1}
score = maximum = 0.0
missing_must = []
for row in rows:
    priority, state = row["priority"], row["clone"].strip().lower()
    if priority not in weights or state == "skip":
        continue
    weight = weights[priority]
    maximum += weight
    score += weight * ({"yes": 1, "partial": .5, "no": 0}.get(state, 0))
    if priority == "must" and state != "yes":
        missing_must.append(row["feature"])
print(f"Functional parity: {score:.1f}/{maximum:.1f} ({score / maximum * 100:.1f}%)")
if missing_must:
    print("Not shippable until these must-haves are verified: " + "; ".join(missing_must))
else:
    print("All must-have rows are marked complete; physical acceptance tests still apply.")
