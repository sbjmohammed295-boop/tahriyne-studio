#!/usr/bin/env python3
"""Guard the 2.8 base: the built APK must contain exactly the classes his 2.8 APK has,
plus the four known additions. Anything else appearing or disappearing fails the check.

usage: check-base-classes.py <built.apk> [--baseline tools/base28-classes.txt] [--update]
"""
import struct
import sys
import zipfile

KNOWN_EXTRA = {
    "Lio/github/abdurazaaqmohammed/agent/TextWindow;",
    "Lio/github/abdurazaaqmohammed/agent/TextWindow$Part;",
    "Lio/github/abdurazaaqmohammed/agent/LanguagePacks;",
    "Lio/github/abdurazaaqmohammed/agent/OpenFileBridge;",
    # Stage 1 of the 2.8 line: the free-AI request policy, added on purpose.
    "Lio/github/abdurazaaqmohammed/agent/ProviderRequestPolicy;",
}

# Whole packages added on purpose. A new file in one of these is expected; anything else is drift.
KNOWN_EXTRA_PACKAGES = (
    "Lio/github/abdurazaaqmohammed/medback/",
)


def dex_classes(data):
    if data[:4] != b"dex\n":
        return set()
    str_off = struct.unpack_from("<I", data, 0x3C)[0]
    type_size, type_off = struct.unpack_from("<II", data, 0x40)
    cls_size, cls_off = struct.unpack_from("<II", data, 0x60)

    def string_at(index):
        off = struct.unpack_from("<I", data, str_off + 4 * index)[0]
        # dex string data is a ULEB128 length followed by the bytes
        pos = off
        while data[pos] & 0x80:
            pos += 1
        pos += 1
        end = data.index(b"\0", pos)
        return data[pos:end].decode("utf-8", "replace")

    types = [struct.unpack_from("<I", data, type_off + 4 * i)[0] for i in range(type_size)]
    out = set()
    for i in range(cls_size):
        class_idx = struct.unpack_from("<I", data, cls_off + 32 * i)[0]
        out.add(string_at(types[class_idx]))
    return out


def apk_classes(path):
    out = set()
    with zipfile.ZipFile(path) as archive:
        for name in archive.namelist():
            if name.startswith("classes") and name.endswith(".dex"):
                out |= dex_classes(archive.read(name))
    return out


def is_declared_addition(name):
    if name in KNOWN_EXTRA:
        return True
    return any(name.startswith(pkg) for pkg in KNOWN_EXTRA_PACKAGES)


def is_compiler_generated(name):
    """Lambdas and anonymous classes are compiler output: their count moves with any edit."""
    return "$$ExternalSyntheticLambda" in name or "$ExternalSynthetic" in name


def main(argv):
    apk = argv[1]
    baseline_path = "tools/base28-classes.txt"
    update = "--update" in argv
    if "--baseline" in argv:
        baseline_path = argv[argv.index("--baseline") + 1]
    current = apk_classes(apk)
    if update:
        with open(baseline_path, "w", encoding="utf-8") as handle:
            handle.write("\n".join(sorted(current)) + "\n")
        print("baseline updated: %d classes" % len(current))
        return 0
    with open(baseline_path, encoding="utf-8") as handle:
        baseline = {line.strip() for line in handle if line.strip()}
    gone = sorted(name for name in baseline - current if not is_compiler_generated(name))
    added = sorted(name for name in current - baseline
                   if not is_compiler_generated(name) and not is_declared_addition(name))
    unexpected_known = sorted(current - baseline - set(added))
    print("baseline %d, built %d" % (len(baseline), len(current)))
    print("known additions present: %d" % len(unexpected_known))
    for name in unexpected_known:
        print("  + known:", name)
    for name in gone:
        print("  - missing:", name)
    for name in added:
        print("  + unexpected:", name)
    if gone or added:
        print("BASE DRIFT: the 2.8 base changed outside the declared additions")
        return 1
    print("base matches his 2.8 APK plus the known additions listed above")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
