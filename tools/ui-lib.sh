# tools/ 下脚本共用的界面操作（照 uiautomator dump 里的 resource-id 找控件，不受界面语言影响）。
# 用之前设好 SERIAL、PKG；用法：. "$(dirname "$0")/ui-lib.sh"
UI_XML=/data/local/tmp/lma/ui.xml
adb_() { adb -s "$SERIAL" "$@"; }
sh_() { adb_ shell "$@" | tr -d '\r'; }

ui_dump() {
    sh_ mkdir -p /data/local/tmp/lma >/dev/null
    sh_ uiautomator dump "$UI_XML" >/dev/null 2>&1
    sh_ cat "$UI_XML"
    sh_ rm -f "$UI_XML" >/dev/null
}

ui_has() { ui_dump | grep -q "resource-id=\"$1\""; }

# 点 resource-id 是 $1 的控件的中心。
tap_tag() {
    local bounds x1 y1 x2 y2
    bounds=$(ui_dump | grep -o "resource-id=\"$1\"[^>]*bounds=\"[^\"]*\"" | grep -o 'bounds="[^"]*"' | head -n 1)
    [ -n "$bounds" ] || { echo "界面上找不到 $1" >&2; return 1; }
    read -r x1 y1 x2 y2 < <(echo "$bounds" | tr -c '0-9\n' ' ')
    sh_ input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
}

# 在输入框里打一句（只能是 ASCII，不带空格）并发送。
say() {
    tap_tag input || return 1
    sleep 0.5
    sh_ input text "$1"
    sleep 0.5
    sh_ input keyevent 111
    sleep 0.5
    tap_tag send
}

# 等这一轮结束：先等停止键出现（最多 10 秒），再等它消失（最多 $1 秒）。结束了返回 0。
wait_turn() {
    local i
    for i in $(seq 1 10); do ui_has stop && break; sleep 1; done
    for i in $(seq 1 "$1"); do ui_has stop || return 0; sleep 1; done
    return 1
}

# 等对话页能发话（会话开好了：状态行的模型能点，说明核心交了会话的配置项），最多 $1 秒。
wait_ready() {
    local i
    for i in $(seq 1 "$1"); do
        if ui_dump | grep -q 'resource-id="model"[^>]*enabled="true"'; then return 0; fi
        sleep 1
    done
    return 1
}
