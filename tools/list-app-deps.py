#!/usr/bin/env python3
"""写「开源许可」页里应用自己用的依赖的清单（app/src/main/res/raw/licenses_app_deps.txt）：每行「group:artifact:版本  许可证」。

    ./gradlew :app:dependencies --configuration releaseRuntimeClasspath > deps.txt
    tools/list-app-deps.py deps.txt

版本取 gradle 实际选中的那个（`->` 后面的）。许可证读 gradle 缓存里每个包的 pom（pom 没写的照它的父 pom）；
认不出是 Apache-2.0 的报错停下，不写文件——加了别的许可证的依赖时要人看一眼，并把原文加进 res/raw。"""
import glob
import os
import re
import sys

APACHE = {"Apache-2.0", "The Apache Software License, Version 2.0", "The Apache License, Version 2.0",
          "Apache License, Version 2.0"}
CACHE = os.path.expanduser("~/.gradle/caches/modules-2/files-2.1")


def pom(g, a, v):
    found = glob.glob(f"{CACHE}/{g}/{a}/{v}/*/*.pom")
    return open(found[0]).read() if found else None


def licenses(g, a, v, depth=0):
    text = pom(g, a, v)
    if text is None:
        return set()
    names = {n.strip() for n in re.findall(r"<license>\s*<name>([^<]+)</name>", text)}
    if names or depth > 3:
        return names
    parent = re.search(r"<parent>\s*<groupId>([^<]+)</groupId>\s*<artifactId>([^<]+)</artifactId>\s*<version>([^<]+)</version>", text)
    return licenses(*parent.groups(), depth + 1) if parent else set()


def main():
    chosen = {}
    for line in open(sys.argv[1]):
        m = re.search(r"--- (\S+)(?: -> (\S+))?", line)
        if not m:
            continue
        parts = m.group(1).split(":")
        if len(parts) not in (2, 3):
            continue
        g, a = parts[0], parts[1]
        v = m.group(2) or (parts[2] if len(parts) == 3 else None)
        if v and not a.endswith("-bom"):
            chosen[(g, a)] = v
    if not chosen:
        sys.exit("gradle 的输出里没有依赖")
    rows, bad = [], []
    for (g, a), v in sorted(chosen.items()):
        names = licenses(g, a, v)
        if names and names <= APACHE:
            rows.append(f"{g}:{a}:{v}  Apache-2.0")
        else:
            bad.append(f"{g}:{a}:{v} {sorted(names) or '找不到 pom'}")
    if bad:
        sys.exit("认不出许可证：\n" + "\n".join(bad))
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "res", "raw",
                       "licenses_app_deps.txt")
    with open(out, "w") as f:
        f.write("\n".join(rows) + "\n")
    print(f"写了 {len(rows)} 个依赖")


main()
