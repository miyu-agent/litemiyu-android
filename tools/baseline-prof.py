#!/usr/bin/env python3
"""把设备上取出来的画像（`pm dump-profiles --dump-classes-and-methods` 的输出，可以给几份）整理成预编译清单
app/src/main/baseline-prof.txt（AGP 认这个位置，打包时编成 assets/dexopt/baseline.prof）。

    tools/baseline-prof.py <画像.txt>…            写 app/src/main/baseline-prof.txt
    tools/baseline-prof.py --check <画像.txt>…    只检查、打印统计，不写文件

做的事：
- 只留我们自己的包和 Compose、协程、Kotlin 标准库、activity-compose 的规则（别的库自带清单，AGP 会一起并进来；
  平台的类在系统的启动镜像里早就编好了，写了也没用）。
- 去掉数组类（`[L…;`）和方法后面 ART 记的内联缓存（`+]L…;` 那一段：AGP 的规则语法不认）。
- 几份画像里同一条规则的标志（H、S、P）取并集；按字典序排、去重，重新生成时差异好看。
- 检查流式那条路上的类都在（Markdown 解析、消息列表、正在长的回答、Engine 的节流、Compose 的文字排版），
  缺了就报错停下、不写文件：多半是走场面的时候没走到流式。
"""
import os
import re
import sys

KEEP = (
    "Lio/github/miyu_agent/litemiyu/",
    "Landroidx/compose/",
    "Landroidx/activity/compose/",
    "Lkotlinx/coroutines/",
    "Lkotlin/",
)

# 流式那条路上必须有的规则（前缀匹配类名）。名字换了就照新的改这里。
MUST = (
    "Lio/github/miyu_agent/litemiyu/markdown/BlockParser",
    "Lio/github/miyu_agent/litemiyu/markdown/InlineParser",
    "Lio/github/miyu_agent/litemiyu/ui/chat/MessageList",
    "Lio/github/miyu_agent/litemiyu/engine/Engine",
    "Lio/github/miyu_agent/litemiyu/engine/Transcript",
    "Landroidx/compose/ui/text/",
    "Landroidx/compose/foundation/lazy/",
    "Landroidx/compose/runtime/",
)

LINE = re.compile(r"^([HSP]*)(L[^;]+;)(->.*)?$")


def read(paths):
    rules = {}
    for path in paths:
        for raw in open(path, encoding="utf-8"):
            raw = raw.strip()
            if not raw or raw.startswith("["):
                continue  # 数组类：AGP 的规则语法不认，数组也不用预先编
            m = LINE.match(raw)
            if not m:
                sys.exit(f"{path}：看不懂这一行：{raw[:120]}")
            flags, cls, member = m.group(1), m.group(2), m.group(3) or ""
            if not cls.startswith(KEEP):
                continue
            if member:
                member = member.split("+", 1)[0]  # 去掉内联缓存
            key = cls + member
            rules[key] = rules.get(key, set()) | set(flags)
    return rules


def main():
    args = sys.argv[1:]
    check = args[:1] == ["--check"]
    paths = args[1:] if check else args
    if not paths:
        sys.exit(__doc__)
    rules = read(paths)
    methods = sum(1 for k in rules if "->" in k)
    print(f"规则 {len(rules)} 条：方法 {methods}、类 {len(rules) - methods}")
    for prefix in KEEP:
        print(f"  {prefix:40} {sum(1 for k in rules if k.startswith(prefix))}")
    missing = [p for p in MUST if not any(k.startswith(p) for k in rules)]
    if missing:
        sys.exit("流式那条路上的这些类一条规则都没有（走场面时没走到流式？）：\n  " + "\n  ".join(missing))
    if check:
        return
    order = "HSP"
    lines = ["".join(f for f in order if f in rules[k]) + k for k in sorted(rules)]
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "baseline-prof.txt")
    with open(out, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    print(f"写好 {os.path.normpath(out)}")


if __name__ == "__main__":
    main()
