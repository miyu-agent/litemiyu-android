#!/bin/sh
# 给装在设备上的应用放一份只有假模型的供应商配置（tools/fake-model-scenes.py），并 adb reverse 假模型的端口。
# 应用自己不写配置文件（界面只走 ACP）；配供应商的界面做好以前，开发、量测时用这个脚本从外面放。
#
# 用法：tools/fake-config.sh -s <序列号> [-p <端口>] [-l] [-P <供应商> -M <模型>]
#   -l 供应商、模型的名字照真的那么长（magpie、opencode-go/deepseek-v4.1-flash），截图看排版用。
#   -P、-M 自己给供应商、模型的名字（例如 opencode-go、deepseek-v4.1-flash：模型编号短、供应商名长的那一种配法）。
#   要求设备上装的是 debug 包（用 run-as 写应用的私有目录）。release 包要量时：先装 debug 包、跑这个脚本，再用同一把
#   签名的 release 包 `adb install -r` 盖上去（数据留着）。
#   假模型由调用的一方另起：python3 tools/fake-model-scenes.py <端口> <请求日志>
set -eu
SERIAL=""
PORT=18951
PROV=fake
M1=m1
while [ $# -gt 0 ]; do
    case $1 in
        -s) SERIAL=$2; shift 2 ;;
        -p) PORT=$2; shift 2 ;;
        -l) PROV=magpie; M1=opencode-go/deepseek-v4.1-flash; shift ;;
        -P) PROV=$2; shift 2 ;;
        -M) M1=$2; shift 2 ;;
        *) echo "fake-config.sh：不认识的参数 $1" >&2; exit 2 ;;
    esac
done
[ -n "$SERIAL" ] || { echo "fake-config.sh：要用 -s 给设备序列号" >&2; exit 2; }
ROOT=$(cd "$(dirname "$0")/.." && pwd)
PKG=$(sed -n 's/^litemiyu\.applicationId=//p' "$ROOT/gradle.properties")
a() { adb -s "$SERIAL" "$@"; }

a shell run-as "$PKG" mkdir -p files/litemiyu/config
# 假密钥只是占位的字，走核心读密钥的正常路子（secrets.toml）。模型目录指到没人听的端口，免得核心去网上取。
a shell run-as "$PKG" sh -c "'cat > files/litemiyu/config/secrets.toml'" <<EOT
fake-model = "placeholder-not-a-real-key"
EOT
a shell run-as "$PKG" sh -c "'cat > files/litemiyu/config/config.toml'" <<EOT
[providers.$PROV]
driver = "openai-chat"
base_url = "http://127.0.0.1:$PORT/v1"
key = { secret = "fake-model" }

[providers.$PROV.models."$M1"]
window = 128000
reasoning = ["low", "high"]

[providers.$PROV.models."m2"]
name = "模型二🙂"
window = 1500

[models]
chat = "$PROV/$M1"

[models.catalog]
url = "http://127.0.0.1:9/api.json"
EOT
a shell run-as "$PKG" chmod 600 files/litemiyu/config/secrets.toml
a reverse "tcp:$PORT" "tcp:$PORT" >/dev/null
echo "已放好假模型的配置（端口 $PORT）"
