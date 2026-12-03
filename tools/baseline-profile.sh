#!/bin/bash
# 重新生成预编译清单（app/src/main/baseline-prof.txt）：在设备上装一个不混淆的 release 包，把应用的各个场面走几遍，
# 让 ART 记下用到的类和方法，取出这份记录，交给 tools/baseline-prof.py 整理成规则。界面的代码改了以后重跑一次。
#
# 用法：tools/baseline-profile.sh -s <序列号> -a <不混淆的 release 包> [-n <遍数>]
#   不混淆的包这样编（只给这里用，不发行）：./gradlew -Plitemiyu.profileGen=true assembleRelease
#     （release 构建类型、不可调试，只是不过 R8；清单照源码里的名字记，正式的包过 R8 时 R8 会把名字改写过来）
#   先起假模型（python3 tools/fake-model-scenes.py <端口> <日志>），装 debug 包跑 tools/fake-config.sh 放好配置，
#   和 tools/stream-perf.sh 一样；这里装的不混淆包用同一把调试密钥签名，盖上去时配置留着。
#   LITEMIYU_INSTALL  装包的命令（拿 APK 路径作最后一个参数），默认 `adb -s <序列号> install -r`。
#
# 要求 Android 13（API 33）及以上：`pm dump-profiles --dump-classes-and-methods` 不用 root；更早的版本要 root，不支持。
# 取出来的原始记录放在 app/build/baseline-profile/（不进仓库）。
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
SERIAL=""
APK=""
ROUNDS=2
while [ $# -gt 0 ]; do
    case $1 in
        -s) SERIAL=$2; shift 2 ;;
        -a) APK=$2; shift 2 ;;
        -n) ROUNDS=$2; shift 2 ;;
        *) echo "baseline-profile.sh：不认识的参数 $1" >&2; exit 2 ;;
    esac
done
[ -n "$SERIAL" ] && [ -f "$APK" ] || { echo "baseline-profile.sh：要用 -s 给序列号、-a 给不混淆的 release 包" >&2; exit 2; }
PKG=$(sed -n 's/^litemiyu\.applicationId=//p' "$ROOT/gradle.properties")
ACTIVITY=io.github.miyu_agent.litemiyu.MainActivity
RECEIVER=$PKG/androidx.profileinstaller.ProfileInstallReceiver
OUT=$ROOT/app/build/baseline-profile
. "$ROOT/tools/ui-lib.sh"

sdk=$(sh_ getprop ro.build.version.sdk)
[ "$sdk" -ge 33 ] || { echo "设备是 API $sdk，要 33 及以上" >&2; exit 1; }

# 包要是不混淆、不可调试的（可调试的包 ART 不按画像编，记下来的也不准）。
dex=$(unzip -p "$APK" 'classes*.dex' | strings | grep -c 'io/github/miyu_agent/litemiyu/markdown/BlockParser' || true)
[ "$dex" -gt 0 ] || { echo "$APK 看起来混淆过（dex 里找不到 markdown/BlockParser），要用 -Plitemiyu.profileGen=true 编的包" >&2; exit 1; }

echo "装 $APK"
${LITEMIYU_INSTALL:-adb -s "$SERIAL" install -r} "$APK"
flags=$(sh_ dumpsys package "$PKG" | grep -m 1 '^ *flags=\[' || true)
case $flags in
    *DEBUGGABLE*) echo "装上的包是可调试的，不能用来记画像" >&2; exit 1 ;;
    "") echo "设备上找不到 $PKG" >&2; exit 1 ;;
esac

# profileinstaller 第一次启动会把库自带的清单写进记录里，混在一起就分不出哪些是真用到的：先让它跳过。
sh_ am broadcast -a androidx.profileinstaller.action.SKIP_FILE --es EXTRA_SKIP_FILE_OPERATION WRITE_SKIP_FILE "$RECEIVER" >/dev/null
sh_ am force-stop "$PKG"
# 以前的记录清不掉：`cmd package compile --reset` 在 API 33 上要 root（「Only the system can clear all profile data」），
# API 34 起的 `pm art clear-app-profiles` 不用。清不掉也不要紧：旧记录是别的 dex 记的，dump-profiles 照现在装的 APK
# 解析，对不上校验和的条目解析不出来；混淆过的旧名字也会被 baseline-prof.py 按包名筛掉。
if [ "$sdk" -ge 34 ]; then sh_ pm art clear-app-profiles "$PKG" >/dev/null; fi

# 点第一个 resource-id 以 $1 开头的控件。
tap_prefix() {
    local id
    id=$(ui_dump | grep -o "resource-id=\"$1[^\"]*\"" | head -n 1 | sed 's/resource-id="//; s/"$//')
    [ -n "$id" ] || { echo "界面上找不到 $1…" >&2; return 1; }
    tap_tag "$id"
}

# 发一句话；界面一时没准备好（刚启动、不混淆的包比正式包慢）就隔两秒再试，三次都不行把当时界面上的控件编号记下来。
say_retry() {
    local i
    for i in 1 2 3; do
        say "$1" && return 0
        sleep 2
    done
    ui_dump | grep -o 'resource-id="[^"]*"' | sort -u > "$OUT/ui-when-failed.txt"
    echo "发不出「$1」，当时界面上的控件编号在 $OUT/ui-when-failed.txt" >&2
    return 1
}

# 界面上是不是我们的应用（不是的话一下也不点：别的应用、桌面一概不碰）。
in_app() { ui_dump | grep -q "package=\"$PKG\""; }

# 返回一页：只在我们的应用里、并且不在对话页（对话页有输入框，再按返回就退到桌面了）时按。
back_in_app() {
    in_app || { echo "前台不是我们的应用，停下" >&2; return 1; }
    ui_has input && return 0
    sh_ input keyevent 4
    sleep 1
}

# 在消息列表上滑一下（只在对话页上）。
swipe() {
    ui_has messages || return 0
    sh_ input swipe 540 "$1" 540 "$2" 300
    sleep 1
}

walk() {
    sh_ am force-stop "$PKG"; sleep 1
    sh_ am start -W -n "$PKG/$ACTIVITY" >/dev/null
    wait_ready 40 || { echo "40 秒内会话没有开好" >&2; return 1; }
    # 长回答的流式、照真模型的一轮（几个工具 + 带格式的总结）、四个工具、先思考再回答。
    for scene in SCENE-LONG SCENE-REAL SCENE-TOOLS SCENE-THINK; do
        say_retry "$scene" || return 1
        wait_turn 180 || echo "$scene：180 秒内这一轮没有结束" >&2
        sleep 2
    done
    # 列表上下滚、展开步骤、点开一步看详情（点开了才按返回）。
    swipe 600 1800; swipe 1800 600; swipe 600 1800
    tap_prefix steps_head_ && sleep 2
    tap_prefix step_ && sleep 2
    back_in_app || return 1
    # 问用户的三道题：每道都跳过。
    say_retry SCENE-ASK || return 1
    for _ in 1 2 3 4 5 6; do
        sleep 2
        ui_has q_skip || break
        tap_tag q_skip
    done
    wait_turn 60 || true
    # 会话菜单、抽屉、设置页（点开第一项）、新会话。每次返回都先确认还在我们的应用里、不在对话页。
    tap_tag more && sleep 2 && { back_in_app || return 1; }
    tap_tag menu && sleep 2
    tap_tag open_settings && sleep 2
    tap_prefix setting_ && sleep 2
    back_in_app || return 1
    back_in_app || return 1
    back_in_app || return 1
    tap_tag menu && sleep 2
    tap_tag new_session && sleep 3
    in_app || { echo "前台不是我们的应用，停下" >&2; return 1; }
    wait_ready 20 || true
}

mkdir -p "$OUT"
for i in $(seq 1 "$ROUNDS"); do
    echo "第 $i 遍"
    walk || { echo "第 $i 遍没走完，停下（没取记录）" >&2; exit 1; }
done

# 让应用把内存里的记录写盘，再把记录转成可读的规则取回来。
sleep 5
sh_ am broadcast -a androidx.profileinstaller.action.SAVE_PROFILE "$RECEIVER" >/dev/null
sleep 2
sh_ am force-stop "$PKG"
sh_ cmd package dump-profiles --dump-classes-and-methods "$PKG"
raw=$OUT/$(date +%Y%m%d-%H%M%S).txt
adb_ pull "/data/misc/profman/$PKG-primary.prof.txt" "$raw" >/dev/null
echo "原始记录：$raw（$(wc -l < "$raw") 行）"
python3 -I "$ROOT/tools/baseline-prof.py" "$raw"
