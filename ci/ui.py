#!/usr/bin/env python3
"""Tiny helper around `uiautomator dump` for the emulator test.

  ui.py dump <name>            save the current UI tree to out/emulator/<name>.xml and list its texts
  ui.py center <needle>        print "x y" for the first node whose text or description contains <needle>
  ui.py exact <needle>         the same, but the whole text or description must equal <needle>
  ui.py edges <name>           print the smallest left and top coordinate in the saved dump <name>
"""
import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET

OUT = os.environ.get("OUT_DIR", "out/emulator")


def dump():
    for _ in range(3):
        subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/ui.xml"], capture_output=True, text=True)
        got = subprocess.run(["adb", "exec-out", "cat", "/sdcard/ui.xml"], capture_output=True)
        data = got.stdout
        if data.strip().startswith(b"<?xml"):
            return data
    return b""


def nodes(data):
    try:
        root = ET.fromstring(data)
    except ET.ParseError:
        return []
    return list(root.iter("node"))


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 2
    cmd, arg = sys.argv[1], sys.argv[2]
    data = b"" if cmd == "edges" else dump()
    if cmd == "dump":
        with open(f"{OUT}/{arg}.xml", "wb") as f:
            f.write(data)
        lines = []
        for n in nodes(data):
            label = n.get("text") or n.get("content-desc")
            if label:
                lines.append(f"{n.get('bounds')} {label}")
        with open(f"{OUT}/{arg}.txt", "w") as f:
            f.write("\n".join(lines) + "\n")
        print(f"{arg}: {len(lines)} labelled nodes")
        return 0
    if cmd == "edges":
        try:
            boxes = []
            for line in open(f"{OUT}/{arg}.txt"):
                m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", line)
                if m:
                    boxes.append(list(map(int, m.groups())))
            print(min(b[0] for b in boxes), min(b[1] for b in boxes))
        except (OSError, ValueError):
            print("none none")
        return 0
    if cmd in ("center", "exact"):
        for n in nodes(data):
            texts = [(n.get("text") or ""), (n.get("content-desc") or "")]
            label = "|".join(texts)
            if cmd == "exact":
                hit = arg.lower() in [t.strip().lower() for t in texts]
            else:
                hit = arg.lower() in label.lower()
            if hit:
                m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", n.get("bounds", ""))
                if m:
                    x1, y1, x2, y2 = map(int, m.groups())
                    print((x1 + x2) // 2, (y1 + y2) // 2)
                    return 0
        return 1
    return 2


if __name__ == "__main__":
    sys.exit(main())
