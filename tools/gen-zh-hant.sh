#!/bin/sh
# 从简体中文的资源生成繁体中文（台湾用词）的资源（docs/04-多语言.md「繁体怎么生成」；做法见 tools/gen-zh-hant.py 开头）。
#
# 用法：tools/gen-zh-hant.sh           生成：写 app/src/main/res/values-b+zh+Hant/*.xml，给 res/raw/pulse.json、
#                                       assets/linux/distros.json 里每个 "zh" 加上 "zh-Hant"。生成的文件进仓库（不装 opencc 也能编）。
#       tools/gen-zh-hant.sh --check   检查：重新生成到临时目录，和仓库里的比；一样退出 0，不一样退出 1（简体的改了、修正表改了，
#                                       没重跑生成）。单元测试 ZhHantGeneratedTest 调它。
# 要 opencc（Arch：pacman -S opencc；Debian：apt install opencc）。没有的退出 3（检查那一条跳过）。
# 不同版本的 opencc 词库可能转得不一样：生成时用的版本记在 tools/zh-hant-overrides.txt 开头，--check 不一样时先看是不是版本不同。
set -eu
ROOT=$(cd "$(dirname "$0")/.." && pwd)
MAIN=$ROOT/app/src/main
FIX=$ROOT/tools/zh-hant-overrides.txt
command -v opencc >/dev/null 2>&1 || { echo "gen-zh-hant：没有 opencc，跳过" >&2; exit 3; }
if [ "${1:-}" = "--check" ]; then
    T=$(mktemp -d)
    trap 'rm -r "$T"' EXIT
    python3 -I "$ROOT/tools/gen-zh-hant.py" "$MAIN" "$FIX" --out "$T"
    bad=0
    diff -r "$T/res/values-b+zh+Hant" "$MAIN/res/values-b+zh+Hant" >&2 || bad=1
    for f in res/raw/pulse.json assets/linux/distros.json; do
        cmp -s "$T/$f" "$MAIN/$f" || { echo "gen-zh-hant：$f 和重新生成的不一样" >&2; bad=1; }
    done
    if [ $bad -ne 0 ]; then
        echo "gen-zh-hant：繁体的资源不是照现在的简体和修正表生成的；跑一次 tools/gen-zh-hant.sh 再提交" >&2
        exit 1
    fi
    exit 0
fi
python3 -I "$ROOT/tools/gen-zh-hant.py" "$MAIN" "$FIX"
echo "已生成 app/src/main/res/values-b+zh+Hant（$(ls "$MAIN/res/values-b+zh+Hant" | wc -l) 个文件），pulse.json、distros.json 加上了 zh-Hant"
