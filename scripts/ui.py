#!/usr/bin/env python3
"""Mittelpunkt des UI-Knotens mit genau diesem Text/Beschreibung aus einem uiautomator-Dump ausgeben (für adb input tap)."""
import re, sys, xml.etree.ElementTree as ET
path, want = sys.argv[1], sys.argv[2]
exact = len(sys.argv) < 4 or sys.argv[3] != "contains"
best = None
for n in ET.parse(path).iter("node"):
    for attr in ("text", "content-desc"):
        v = n.get(attr) or ""
        if (v == want) if exact else (want in v):
            m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
            if m:
                x1, y1, x2, y2 = map(int, m.groups())
                best = best or f"{(x1 + x2) // 2} {(y1 + y2) // 2}"
if not best:
    sys.exit(1)
print(best)
