#!/bin/bash
# 量装在设备上的 release 包：安装包大小，应用进程和核心进程的内存。输出一张 Markdown 表。
#
# 用法：tools/measure.sh -s <序列号> [-a <apk>] [-n <次数>] [-t <表头>] [--su] [--turn]
#   -s  设备序列号（必须给，电脑上可能连着好几台设备）
#   -a  要量大小的 APK，默认 app/build/outputs/apk/release/app-release.apk。设备上装的应该是同一个包。
#   -n  每个场景量几次（取中位数），默认 3
#   -t  表头里写的设备说明，比如「模拟器，x86_64，API 37」
#   --su  核心进程的 smaps_rollup 读不到时，允许用设备上的 `su 0` 读（只在模拟器这类本来就带 su 的设备上用）
#   --turn  也量场景三。要先在电脑上起假模型，并且 `adb reverse` 到应用「假模型端口」的初始值（18931）。
#
# 场景（每次都先结束应用、重新启动）：
#   一：启动后停在首页 15 秒再量。
#   二：启动后点「握手」「新会话」，停 15 秒再量。按钮按 uiautomator dump 里的 resource-id 找，不受界面语言影响。
#   三（要 --turn）：启动后点「配置假模型」「跑一轮」，等记录区出现 turn ended（最多 120 秒），停 15 秒再量。
#       一轮里核心跑一条命令、写一个文件、读回来。
#
# 应用进程：dumpsys meminfo <包名> 的 TOTAL PSS、TOTAL 行的 Private Dirty、App Summary 的 Java Heap、Native Heap（都是 KB）。
# 核心进程：应用的子进程。依次试：直接读 /proc/<pid>/smaps_rollup → run-as → su 0（要 --su）→ dumpsys meminfo <pid>；
#           表里写明用的是哪一种；都读不到就写「读不到」。
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
SERIAL=""
APK=$ROOT/app/build/outputs/apk/release/app-release.apk
RUNS=3
TITLE=""
ALLOW_SU=0
TURN=0
while [ $# -gt 0 ]; do
    case $1 in
        -s) SERIAL=$2; shift 2 ;;
        -a) APK=$2; shift 2 ;;
        -n) RUNS=$2; shift 2 ;;
        -t) TITLE=$2; shift 2 ;;
        --su) ALLOW_SU=1; shift ;;
        --turn) TURN=1; shift ;;
        *) echo "measure.sh：不认识的参数 $1" >&2; exit 2 ;;
    esac
done
[ -n "$SERIAL" ] || { echo "measure.sh：要用 -s 给设备序列号" >&2; exit 2; }
[ -f "$APK" ] || { echo "measure.sh：没有 $APK" >&2; exit 2; }

PKG=$(sed -n 's/^litemiyu\.applicationId=//p' "$ROOT/gradle.properties")
ACTIVITY=io.github.miyu_agent.litemiyu.MainActivity
SETTLE=15
UI_XML=/data/local/tmp/lma/measure-ui.xml

adb_() { adb -s "$SERIAL" "$@"; }
sh_() { adb_ shell "$@" | tr -d '\r'; }

median() { sort -n | awk '{a[NR]=$1} END {if (NR == 0) print "—"; else print a[int((NR + 1) / 2)]}'; }

# ---------- 安装包 ----------
apk_bytes=$(wc -c < "$APK")
# 按 APK 里每个条目压缩后的大小归类（unzip -lv 的第 3 列）。
read -r code res native other < <(unzip -lv "$APK" | awk '
    $1 ~ /^[0-9]+$/ && NF >= 8 {
        name = $8; size = $3
        if (name ~ /^classes[0-9]*\.dex$/) code += size
        else if (name ~ /^lib\//) native += size
        else if (name ~ /^res\// || name == "resources.arsc") res += size
        else other += size
    }
    END { printf "%d %d %d %d\n", code, res, native, other }')

# ---------- 进程 ----------
app_pid() { sh_ pidof "$PKG" | awk '{print $1}'; }

core_pid() {
    local parent=$1
    sh_ ps -A -o PID,PPID,NAME | awk -v p="$parent" '$2 == p && $3 ~ /liblitemiyu/ {print $1; exit}'
}

restart_app() {
    sh_ am force-stop "$PKG" >/dev/null
    sleep 1
    sh_ am start -W -n "$PKG/$ACTIVITY" >/dev/null
}

tap_tag() {
    local tag=$1 bounds
    sh_ mkdir -p /data/local/tmp/lma >/dev/null
    sh_ uiautomator dump "$UI_XML" >/dev/null
    bounds=$(sh_ cat "$UI_XML" | grep -o "resource-id=\"$tag\"[^>]*bounds=\"[^\"]*\"" | grep -o 'bounds="[^"]*"' | head -n 1)
    sh_ rm -f "$UI_XML" >/dev/null
    [ -n "$bounds" ] || { echo "measure.sh：界面上找不到 $tag" >&2; return 1; }
    # bounds="[x1,y1][x2,y2]"
    read -r x1 y1 x2 y2 < <(echo "$bounds" | tr -c '0-9\n' ' ')
    sh_ input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
}

# 打印：TOTAL_PSS PRIVATE_DIRTY JAVA_HEAP NATIVE_HEAP（KB）
app_mem() {
    sh_ dumpsys meminfo "$PKG" | awk '
        $1 == "TOTAL" && $2 ~ /^[0-9]+$/ && !table { pd = $3; table = 1 }
        /Java Heap:/ { jh = $3 }
        /Native Heap:/ { nh = $3 }
        /TOTAL PSS:/ { tp = $3 }
        END { printf "%s %s %s %s\n", tp, pd, jh, nh }'
}

# 打印：方法 PSS RSS PRIVATE_DIRTY（KB）；读不到时打印「读不到 - - -」
core_mem() {
    local pid=$1 out
    out=$(sh_ cat "/proc/$pid/smaps_rollup" 2>/dev/null || true)
    if echo "$out" | grep -q '^Pss:'; then echo "smaps_rollup $(rollup "$out")"; return; fi
    out=$(sh_ run-as "$PKG" cat "/proc/$pid/smaps_rollup" 2>/dev/null || true)
    if echo "$out" | grep -q '^Pss:'; then echo "run-as $(rollup "$out")"; return; fi
    if [ "$ALLOW_SU" = 1 ]; then
        out=$(sh_ su 0 cat "/proc/$pid/smaps_rollup" 2>/dev/null || true)
        if echo "$out" | grep -q '^Pss:'; then echo "su $(rollup "$out")"; return; fi
    fi
    out=$(sh_ dumpsys meminfo "$pid" 2>/dev/null || true)
    if echo "$out" | grep -q 'TOTAL PSS:'; then
        echo "dumpsys $(echo "$out" | awk '
            $1 == "TOTAL" && $2 ~ /^[0-9]+$/ && !table { pd = $3; table = 1 }
            /TOTAL PSS:/ { tp = $3; tr = $6 }
            END { printf "%s %s %s", tp, tr, pd }')"
        return
    fi
    echo "读不到 - - -"
}

rollup() {
    echo "$1" | awk '
        $1 == "Rss:" { rss = $2 } $1 == "Pss:" { pss = $2 }
        $1 == "Private_Dirty:" { pd = $2 }
        END { printf "%s %s %s", pss, rss, pd }'
}

declare -a S1_TP S1_PD S1_JH S1_NH S2_TP S2_PD S2_JH S2_NH S3_TP S3_PD S3_JH S3_NH
declare -a C2_PSS C2_RSS C2_PD C3_PSS C3_RSS C3_PD
core_how=""
session_ok=0
session_err=0
turn_ok=0
turn_bad=0

# 停够以后量应用和核心。打印：应用 TOTAL_PSS PRIVATE_DIRTY JAVA_HEAP NATIVE_HEAP、核心 方法 PSS RSS PRIVATE_DIRTY
measure_both() {
    local tp pd jh nh apid cpid how c_pss=- c_rss=- c_pd=-
    read -r tp pd jh nh < <(app_mem)
    apid=$(app_pid)
    cpid=$(core_pid "$apid")
    if [ -n "$cpid" ]; then
        read -r how c_pss c_rss c_pd < <(core_mem "$cpid")
    else
        how="找不到核心进程"
    fi
    echo "$tp $pd $jh $nh $how $c_pss $c_rss $c_pd"
}

for i in $(seq 1 "$RUNS"); do
    restart_app
    sleep "$SETTLE"
    read -r tp pd jh nh < <(app_mem)
    S1_TP+=("$tp"); S1_PD+=("$pd"); S1_JH+=("$jh"); S1_NH+=("$nh")
    echo "场景一 第 $i 次：应用 PSS $tp KB" >&2
done

for i in $(seq 1 "$RUNS"); do
    restart_app
    sleep 3
    since=$(sh_ date +%s)
    tap_tag btn_handshake
    sleep 3
    tap_tag btn_new_session
    sleep "$SETTLE"
    read -r tp pd jh nh how c_pss c_rss c_pd < <(measure_both)
    S2_TP+=("$tp"); S2_PD+=("$pd"); S2_JH+=("$jh"); S2_NH+=("$nh")
    reply=$(adb_ logcat -d -s LiteMiyuA2 -T "$since.000" | grep 'acp< ' | grep '"id":2[,}]' || true)
    if echo "$reply" | grep -q '"sessionId"'; then
        session_ok=$((session_ok + 1))
    elif [ -n "$reply" ]; then
        session_err=$((session_err + 1))
    fi
    core_how=$how
    if [ "$c_pss" != - ]; then C2_PSS+=("$c_pss"); C2_RSS+=("$c_rss"); C2_PD+=("$c_pd"); fi
    echo "场景二 第 $i 次：应用 PSS $tp KB，核心（$how）PSS $c_pss KB" >&2
done

if [ "$TURN" = 1 ]; then
    for i in $(seq 1 "$RUNS"); do
        restart_app
        sleep 3
        since=$(sh_ date +%s)
        tap_tag btn_configure_fake
        sleep 2
        tap_tag btn_run_turn
        ended=""
        for _ in $(seq 1 60); do
            sleep 2
            ended=$(adb_ logcat -d -s LiteMiyuA2 -T "$since.000" | grep -oE 'turn ended: stopReason=[a-z_]+|turn ended with an error|turn not started' | head -n 1 || true)
            [ -n "$ended" ] && break
        done
        if [ "$ended" = "turn ended: stopReason=end_turn" ]; then turn_ok=$((turn_ok + 1)); else turn_bad=$((turn_bad + 1)); fi
        sleep "$SETTLE"
        read -r tp pd jh nh how c_pss c_rss c_pd < <(measure_both)
        S3_TP+=("$tp"); S3_PD+=("$pd"); S3_JH+=("$jh"); S3_NH+=("$nh")
        core_how=$how
        if [ "$c_pss" != - ]; then C3_PSS+=("$c_pss"); C3_RSS+=("$c_rss"); C3_PD+=("$c_pd"); fi
        echo "场景三 第 $i 次：${ended:-120 秒内没有结束}；应用 PSS $tp KB，核心（$how）PSS $c_pss KB" >&2
    done
fi

sh_ am force-stop "$PKG" >/dev/null
sh_ rmdir /data/local/tmp/lma >/dev/null 2>&1 || true

m() { printf '%s\n' "$@" | median; }

echo
echo "### ${TITLE:-（没写设备说明）}：$PKG"
echo
echo "安装包 $(basename "$APK")：$apk_bytes 字节（APK 里压缩后的大小：代码 $code，资源 $res，原生库 $native，其他 $other）"
echo
# 一个格子：有数就取中位数，没量的写「—」。
cell() { if [ $# -gt 0 ]; then m "$@"; else echo "—"; fi; }
if [ "$TURN" = 1 ]; then
    echo "| 项目（KB，$RUNS 次的中位数） | 场景一：首页停 15 秒 | 场景二：握手、新会话后停 15 秒 | 场景三：跑完一轮后停 15 秒 |"
    echo "|---|---|---|---|"
    row() { echo "| $1 | $2 | $3 | $4 |"; }
else
    echo "| 项目（KB，$RUNS 次的中位数） | 场景一：首页停 15 秒 | 场景二：握手、新会话后停 15 秒 |"
    echo "|---|---|---|"
    row() { echo "| $1 | $2 | $3 |"; }
fi
row "应用 TOTAL PSS" "$(m "${S1_TP[@]}")" "$(m "${S2_TP[@]}")" "$(cell "${S3_TP[@]}")"
row "应用 Private Dirty" "$(m "${S1_PD[@]}")" "$(m "${S2_PD[@]}")" "$(cell "${S3_PD[@]}")"
row "应用 Java Heap（PSS）" "$(m "${S1_JH[@]}")" "$(m "${S2_JH[@]}")" "$(cell "${S3_JH[@]}")"
row "应用 Native Heap（PSS）" "$(m "${S1_NH[@]}")" "$(m "${S2_NH[@]}")" "$(cell "${S3_NH[@]}")"
if [ "${#C2_PSS[@]}" -gt 0 ] || [ "${#C3_PSS[@]}" -gt 0 ]; then
    row "核心 PSS（$core_how）" "—" "$(cell "${C2_PSS[@]}")" "$(cell "${C3_PSS[@]}")"
    row "核心 RSS（$core_how）" "—" "$(cell "${C2_RSS[@]}")" "$(cell "${C3_RSS[@]}")"
    row "核心 Private Dirty（$core_how）" "—" "$(cell "${C2_PD[@]}")" "$(cell "${C3_PD[@]}")"
else
    row "核心进程" "—" "$core_how" "$core_how"
fi
echo
echo "场景二 $RUNS 次里，session/new 回了会话编号 $session_ok 次、回了错误 $session_err 次（按应用日志 LiteMiyuA2 里 id 2 的回答数）。"
if [ "$TURN" = 1 ]; then
    echo "场景三 $RUNS 次里，一轮以 end_turn 结束 $turn_ok 次，没有正常结束 $turn_bad 次。"
fi
