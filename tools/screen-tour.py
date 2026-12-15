"""
A tour of Libri's screens on a running emulator or phone, by what its accessibility tree shows: on each screen every
part the tour expects is there, every key stands inside the screen, no two keys overlap, and each is large enough to
touch. Python's standard library and adb only.

    python tools/screen-tour.py [--package io.github.sadsnake1.libri.debug] [--shots DIR]

Start it with the app installed and a library in it. Exits 1 when a check fails, and says which screen and part.
"""
import argparse
import os
import re
import shutil
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

# The smallest key to touch, in dp (Tokens.TOUCH is 44; 40 leaves room for rounding at odd densities).
LEAST_TOUCH_DP = 40
# A part's view reaches past its shape for its shadow's room, so two parts side by side or one under another meet in a
# strip that thin by design: an overlap counts only when it is thicker than two such rooms, in dp.
SHADOW_ROOMS_DP = 24


def adb_path():
    home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if home:
        for name in ("adb.exe", "adb"):
            p = os.path.join(home, "platform-tools", name)
            if os.path.isfile(p):
                return p
    found = shutil.which("adb")
    if not found:
        sys.exit("adb not found: set ANDROID_HOME or put adb on the PATH")
    return found


ADB = adb_path()


def adb(*args):
    return subprocess.run([ADB, *args], capture_output=True).stdout.decode("utf-8", "replace")


class Node:
    def __init__(self, label, bounds, clickable, cut=False):
        self.label = label
        self.left, self.top, self.right, self.bottom = bounds
        self.clickable = clickable
        # Cut off by the edge of the list it scrolls in: only part of it shows, so its size says nothing.
        self.cut = cut

    def area(self):
        return max(0, self.right - self.left) * max(0, self.bottom - self.top)

    def overlap(self, other):
        """How thick the strip the two share is, in px (its narrower side), 0 when they do not meet."""
        w = min(self.right, other.right) - max(self.left, other.left)
        h = min(self.bottom, other.bottom) - max(self.top, other.top)
        return min(w, h) if w > 0 and h > 0 else 0

    def contains(self, other):
        return self.left <= other.left and self.top <= other.top and self.right >= other.right and self.bottom >= other.bottom

    def __repr__(self):
        return f'"{self.label}" [{self.left},{self.top}][{self.right},{self.bottom}]'


BOUNDS = re.compile(r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]")


def screen_nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/tour.xml")
    xml = adb("exec-out", "cat", "/sdcard/tour.xml")
    start = xml.find("<?xml")
    if start < 0:
        return []
    root = ET.fromstring(xml[start:].strip())
    out = []

    def walk(n, frame):
        m = BOUNDS.match(n.get("bounds", ""))
        box = tuple(int(v) for v in m.groups()) if m else None
        if box and n.get("scrollable") == "true":
            frame = box
        if box and n.tag == "node":
            label = n.get("text") or n.get("content-desc") or ""
            cut = frame is not None and (box[1] <= frame[1] or box[3] >= frame[3])
            out.append(Node(label, box, n.get("clickable") == "true", cut))
        for child in n:
            walk(child, frame)

    walk(root, None)
    return out


def screen_size():
    # The override when there is one: it is listed last.
    w, h = re.findall(r"(\d+)x(\d+)", adb("shell", "wm", "size"))[-1]
    return int(w), int(h)


def density():
    out = adb("shell", "wm", "density")
    values = re.findall(r"(\d+)", out)
    return int(values[-1]) / 160.0


def find(nodes, label):
    q = label.lower()
    exact = [n for n in nodes if n.label.lower() == q]
    if exact:
        return exact[0]
    near = [n for n in nodes if q in n.label.lower()]
    return near[0] if near else None


def tap(label, wait=2.0):
    for _ in range(3):
        n = find(screen_nodes(), label)
        if n:
            adb("shell", "input", "tap", str((n.left + n.right) // 2), str((n.top + n.bottom) // 2))
            time.sleep(wait)
            return True
        time.sleep(1.0)
    return False


def back(wait=1.5):
    adb("shell", "input", "keyevent", "4")
    time.sleep(wait)


def check(name, expect, width, height, d, problems):
    nodes = screen_nodes()
    for label in expect:
        if not find(nodes, label):
            problems.append(f"{name}: no part says \"{label}\"")
    keys = [n for n in nodes if n.clickable and n.area() > 0 and n.label]
    for k in keys:
        if k.left < 0 or k.top < 0 or k.right > width or k.bottom > height:
            problems.append(f"{name}: {k} runs past the screen")
        if not k.cut and min(k.right - k.left, k.bottom - k.top) < LEAST_TOUCH_DP * d - 1:
            problems.append(f"{name}: {k} is smaller than {LEAST_TOUCH_DP} dp to touch")
    for i, a in enumerate(keys):
        for b in keys[i + 1:]:
            if a.contains(b) or b.contains(a):
                continue
            if a.overlap(b) > SHADOW_ROOMS_DP * d:
                problems.append(f"{name}: {a} and {b} overlap")
    return nodes


TOUR = [
    # (screen, how to get there, what it shows)
    ("Read shelf", [("tap", "Read")], ["Search", "Read", "Listen", "Stats"]),
    ("Listen shelf", [("tap", "Listen")], ["Search", "Read", "Listen", "Stats"]),
    ("Stats", [("tap", "Stats")], ["Reviews", "Insights", "Library", "See all", "See more", "See data"]),
    ("Insights", [("tap", "See more")], ["Insights", "Change the period"]),
    ("Library page", [("back", ""), ("tap", "See data")], ["Library", "On your shelves", "Formats"]),
    ("Reviews", [("back", ""), ("tap", "See all")], ["Reviews"]),
    ("Settings", [("back", ""), ("tap", "Read"), ("tap", "Settings")], ["Settings"]),
]


def main():
    ap = argparse.ArgumentParser(description=__doc__.strip().split("\n")[0])
    ap.add_argument("--package", default="io.github.sadsnake1.libri.debug")
    ap.add_argument("--shots", default="", help="a folder for a screenshot of each screen")
    args = ap.parse_args()
    if args.shots:
        os.makedirs(args.shots, exist_ok=True)
    adb("shell", "am", "start", "-n", f"{args.package}/libri.app.shell.MainActivity")
    time.sleep(6)
    # Back to the shelf, whatever was open.
    for _ in range(4):
        if find(screen_nodes(), "Search"):
            break
        back()
    width, height = screen_size()
    d = density()
    problems = []
    for name, steps, expect in TOUR:
        for what, label in steps:
            if what == "back":
                back()
            elif not tap(label):
                problems.append(f"{name}: nothing to tap says \"{label}\"")
        check(name, expect, width, height, d, problems)
        if args.shots:
            path = os.path.join(args.shots, re.sub(r"[^a-z0-9]+", "-", name.lower()) + ".png")
            with open(path, "wb") as f:
                f.write(subprocess.run([ADB, "exec-out", "screencap", "-p"], capture_output=True).stdout)
        print(("ok   " if not any(p.startswith(name + ":") for p in problems) else "FAIL ") + name)
    back()
    for p in problems:
        print("  " + p)
    sys.exit(1 if problems else 0)


if __name__ == "__main__":
    main()
