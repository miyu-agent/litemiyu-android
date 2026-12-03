#!/bin/bash
# 量流式输出时的帧时间和内存：发 SCENE-LONG（假模型流式出约 200 行的 Markdown，一段一段有小间隔），
# 这一段时间里的帧用 `dumpsys gfxinfo <包名>` 的汇总报卡顿帧的比例和帧时间的分位数；流式中途和结束后各量一次内存。
#
# 用法：tools/stream-perf.sh -s <序列号> [-n <次数>] [-t <表头>] [-c <场面>]
#   -c 默认 SCENE-LONG；SCENE-REAL 是照真模型的一轮（先说一句、连着几个工具、最后一段带格式的总结）。
#   先起假模型（python3 tools/fake-model-scenes.py 18951 <日志>）、tools/fake-config.sh 放好配置。
#   模拟器是软件渲染，数只能自己和自己比；真机上照样跑。
#
# 每次：重新启动应用，等会话开好，`gfxinfo reset`，发 SCENE-LONG；开始后 5 秒量一次内存（流式中途），等这一轮结束，
# 取 gfxinfo；停 15 秒再量一次内存。输出一张 Markdown 表，每次一行，最后一行是中位数。
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
SERIAL=""
RUNS=3
TITLE=""
SCENE=SCENE-LONG
while [ $# -gt 0 ]; do
    case $1 in
        -s) SERIAL=$2; shift 2 ;;
        -n) RUNS=$2; shift 2 ;;
        -t) TITLE=$2; shift 2 ;;
        -c) SCENE=$2; shift 2 ;;
        *) echo "stream-perf.sh：不认识的参数 $1" >&2; exit 2 ;;
    esac
done
[ -n "$SERIAL" ] || { echo "stream-perf.sh：要用 -s 给设备序列号" >&2; exit 2; }
PKG=$(sed -n 's/^litemiyu\.applicationId=//p' "$ROOT/gradle.properties")
ACTIVITY=io.github.miyu_agent.litemiyu.MainActivity
. "$ROOT/tools/ui-lib.sh"

# 打印：TOTAL_PSS JAVA_HEAP NATIVE_HEAP（KB）
mem() {
    sh_ dumpsys meminfo "$PKG" | awk '
        /Java Heap:/ { jh = $3 } /Native Heap:/ { nh = $3 } /TOTAL PSS:/ { tp = $3 }
        END { printf "%s %s %s\n", tp, jh, nh }'
}

# 打印：总帧数 卡顿帧 卡顿比例 50分位 90分位 95分位 99分位（毫秒） 主线程慢的帧（Number Slow UI thread）
frames() {
    sh_ dumpsys gfxinfo "$PKG" | awk '
        /Total frames rendered:/ { total = $4 }
        /Janky frames:/ && !jank { jank = $3; pct = $4; gsub(/[()]/, "", pct) }
        /^50th percentile:/ { p50 = $3 } /^90th percentile:/ { p90 = $3 }
        /^95th percentile:/ { p95 = $3 } /^99th percentile:/ { p99 = $3 }
        /Number Slow UI thread:/ && slow == "" { slow = $5 }
        END { gsub(/ms/, "", p50); gsub(/ms/, "", p90); gsub(/ms/, "", p95); gsub(/ms/, "", p99)
              printf "%s %s %s %s %s %s %s %s\n", total, jank, pct, p50, p90, p95, p99, slow }'
}

median() { sort -n | awk '{a[NR]=$1} END {if (NR == 0) print "—"; else print a[int((NR + 1) / 2)]}'; }

echo "### ${TITLE:-（没写设备说明）}：$SCENE"
echo
echo "| 次 | 帧数 | 卡顿帧 | 卡顿比例 | 主线程慢的帧 | 帧时间 50/90/95/99 分位（ms） | 流式中 PSS / Java / Native（KB） | 结束后 15 秒 PSS / Java / Native（KB） | 用时（秒） |"
echo "|---|---:|---:|---:|---:|---|---|---|---:|"
declare -a J P S M1 M2
for i in $(seq 1 "$RUNS"); do
    sh_ am force-stop "$PKG" >/dev/null
    sleep 1
    sh_ am start -W -n "$PKG/$ACTIVITY" >/dev/null
    wait_ready 30 || { echo "第 $i 次：30 秒内会话没有开好" >&2; continue; }
    sh_ dumpsys gfxinfo "$PKG" reset >/dev/null
    start=$(date +%s)
    say "$SCENE"
    sleep 5
    read -r mp mj mn < <(mem)
    wait_turn 180 || echo "第 $i 次：180 秒内这一轮没有结束" >&2
    took=$(( $(date +%s) - start ))
    read -r total jank pct p50 p90 p95 p99 slow < <(frames)
    sleep 15
    read -r ep ej en < <(mem)
    echo "| $i | $total | $jank | $pct | $slow | $p50/$p90/$p95/$p99 | $mp / $mj / $mn | $ep / $ej / $en | $took |"
    J+=("${pct%\%}"); P+=("$p90"); S+=("$slow"); M1+=("$mp"); M2+=("$ep")
done
sh_ am force-stop "$PKG" >/dev/null
m() { printf '%s\n' "$@" | median; }
echo
echo "中位数：卡顿比例 $(m "${J[@]}")%，主线程慢的帧 $(m "${S[@]}")，90 分位帧时间 $(m "${P[@]}") ms，流式中 PSS $(m "${M1[@]}") KB，结束后 PSS $(m "${M2[@]}") KB。"
