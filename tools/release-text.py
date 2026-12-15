#!/usr/bin/env python3
"""The text of a GitHub release, written once: the newest entry of What's new (Strings.WhatsNew.RELEASES, the lines
About > What's new shows) and the APK's SHA-256, so the changelog and the app never differ.

    python3 tools/release-text.py ../Libri-121.apk

Run from native/. Prints the title, then the notes to paste; reads nothing but the two files named here and the APK.
"""
import hashlib
import re
import sys

STRINGS = "app/src/main/kotlin/libri/app/kit/Strings.kt"
GRADLE = "app/build.gradle.kts"


def newest_entry(source):
    """The first entry of RELEASES: its date line and its change lines, read as Kotlin string literals."""
    start = source.find("object WhatsNew")
    if start < 0:
        sys.exit("No WhatsNew in " + STRINGS)
    entry = re.compile(r'"((?:[^"\\]|\\.)*)"\s+to\s+listOf\(', re.S).search(source, start)
    if not entry:
        sys.exit("No release in WhatsNew")
    lines, i = [], entry.end()
    item = re.compile(r'\s*"((?:[^"\\]|\\.)*)"\s*,?', re.S)
    while True:
        m = item.match(source, i)
        if not m:
            break
        lines.append(unescape(m.group(1)))
        i = m.end()
    if not source[i:].lstrip().startswith(")"):
        sys.exit("The newest entry of WhatsNew is not a plain list of strings")
    return unescape(entry.group(1)), lines


def unescape(s):
    return s.replace('\\"', '"').replace("\\$", "$").replace("\\\\", "\\")


def release_number(source):
    m = re.search(r"^val releaseNumber = (\d+)", source, re.M)
    if not m:
        sys.exit("No releaseNumber in " + GRADLE)
    return m.group(1)


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    apk = sys.argv[1]
    with open(STRINGS, encoding="utf-8") as f:
        date, lines = newest_entry(f.read())
    with open(GRADLE, encoding="utf-8") as f:
        n = release_number(f.read())
    name = apk.replace("\\", "/").rsplit("/", 1)[-1]
    if name != "Libri-%s.apk" % n:
        print("Note: the APK is %s, the source names release %s." % (name, n), file=sys.stderr)
    print("Tag:   libri-%s" % n)
    print("Title: Libri %s" % n)
    print()
    print(date)
    print()
    for line in lines:
        print("- " + line)
    print()
    print("SHA-256 of %s: `%s`" % (name, sha256(apk)))


if __name__ == "__main__":
    main()
