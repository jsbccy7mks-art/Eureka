#!/usr/bin/env python3
"""Axon for Mac: gathers libmpv and every library it needs into one flat folder, so it can be loaded
from anywhere (the app downloads that folder the first time you turn on in-window playing).

    relocate.py OUT_DIR ROOT_NAME SEARCH_DIR [SEARCH_DIR ...]

Starts from ROOT_NAME (e.g. libmpv.2.dylib) found in the search folders, follows what it needs, copies
all of it into OUT_DIR, points every library at its neighbours (@loader_path) and signs each one
(ad hoc, which is what Apple chips need for a library to load at all). Prints what it did.
"""
import os
import re
import shutil
import subprocess
import sys


def run(*a, check=True):
    r = subprocess.run(a, capture_output=True, text=True)
    if check and r.returncode != 0:
        raise SystemExit("FAILED: %s\n%s" % (" ".join(a), (r.stderr or r.stdout).strip()))
    return r


SYSTEM = ("/usr/lib/", "/System/")


def deps(path):
    """What `path` loads: install names, in order, without repeats (a universal file lists each chip's set)."""
    out = run("otool", "-L", path).stdout
    names = []
    for line in out.splitlines():
        m = re.match(r"\s+(\S+) \(compatibility", line)
        if m and m.group(1) not in names:
            names.append(m.group(1))
    return names


def find(dep, dirs):
    if dep.startswith("/") and os.path.exists(dep):
        return os.path.realpath(dep)
    base = os.path.basename(dep)
    for d in dirs:
        p = os.path.join(d, base)
        if os.path.exists(p):
            return os.path.realpath(p)
    return None


def main():
    out, root, dirs = sys.argv[1], sys.argv[2], sys.argv[3:]
    shutil.rmtree(out, ignore_errors=True)
    os.makedirs(out)
    start = find(root, dirs)
    if not start:
        raise SystemExit("Can't find %s in %s" % (root, dirs))
    copied = {}      # name in the new folder -> the original file
    queue = [(root, start)]
    missing = []
    while queue:
        name, src = queue.pop(0)
        if name in copied:
            continue
        copied[name] = src
        dst = os.path.join(out, name)
        shutil.copyfile(src, dst)
        os.chmod(dst, 0o755)
        for d in deps(src):
            if d.startswith(SYSTEM):
                continue
            base = os.path.basename(d)
            if base in copied:
                continue
            found = find(d, dirs + [os.path.dirname(src)])
            if not found:
                missing.append("%s needs %s" % (name, d))
                continue
            queue.append((base, found))
    if missing:
        print("Libraries that couldn't be found:")
        for m in missing:
            print("  " + m)
        raise SystemExit(1)

    names = set(copied)
    bad = []
    for name in sorted(names):
        path = os.path.join(out, name)
        args = ["install_name_tool", "-id", "@loader_path/" + name]
        for d in deps(path):
            if d.startswith(SYSTEM):
                continue
            base = os.path.basename(d)
            if base == name:
                continue
            if base in names:
                args += ["-change", d, "@loader_path/" + base]
        r = run(*args + [path], check=False)
        if r.returncode != 0:
            bad.append("%s: %s" % (name, r.stderr.strip()))
    if bad:
        print("install_name_tool couldn't change these:")
        for b in bad:
            print("  " + b)
        raise SystemExit(1)
    for name in sorted(names):
        run("codesign", "--force", "-s", "-", "--timestamp=none", os.path.join(out, name))

    # Check: nothing may point outside the folder or the system.
    stray = []
    for name in sorted(names):
        for d in deps(os.path.join(out, name)):
            if d.startswith(SYSTEM) or d == "@loader_path/" + name:
                continue
            if d.startswith("@loader_path/") and d[len("@loader_path/"):] in names:
                continue
            stray.append("%s -> %s" % (name, d))
    total = sum(os.path.getsize(os.path.join(out, n)) for n in names)
    print("%d libraries, %.1f MB" % (len(names), total / 1048576.0))
    for n in sorted(names):
        print("  %-40s %6.1f MB" % (n, os.path.getsize(os.path.join(out, n)) / 1048576.0))
    if stray:
        print("Still pointing outside:")
        for s in stray:
            print("  " + s)
        raise SystemExit(1)


if __name__ == "__main__":
    main()
