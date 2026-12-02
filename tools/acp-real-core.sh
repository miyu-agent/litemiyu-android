#!/bin/sh
# 对着真核心跑 ACP 客户端测试（RealCoreTest）之前、之后在设备上做的事。不碰设备上别的东西：只在 DIR 下面放、删文件。
#
# 用法：tools/acp-real-core.sh prepare|cleanup
#   ANDROID_SERIAL  设备序列号（必须给；每条 adb 命令都带 -s）
#   CORE            核心（x86_64 模拟器用 x86_64 的 liblitemiyu.so）
#   DIR             设备上的目录，默认 /data/local/tmp/lma/acp-test
#   PORT            假模型的端口（本机 127.0.0.1，经 adb reverse 过去），默认 18936
#
# prepare：推核心，建 home、data、tmp、work，写一份只有假模型的配置（两个模型 m1、m2，都写了窗口，m1 另有思考档位；
#          模型表里至少要写一格，核心才把它列进能选的模型），
#          adb reverse。假模型（tools/fake-model-acp.py）由调用的一方另起。
# cleanup：撤 adb reverse，删掉 DIR。
#
# 然后跑测试：
#   LITEMIYU_REAL_CORE=1 ANDROID_SERIAL=… LITEMIYU_CORE_DIR=$DIR ./gradlew :app:testDebugUnitTest \
#       --tests '*RealCoreTest' --rerun
set -eu

: "${ANDROID_SERIAL:?ANDROID_SERIAL 没给}"
DIR=${DIR:-/data/local/tmp/lma/acp-test}
PORT=${PORT:-18936}
a() { adb -s "$ANDROID_SERIAL" "$@"; }

case $DIR in
    /data/local/tmp/lma/?*) ;;
    *) echo "DIR 要在 /data/local/tmp/lma/ 下面（给的是 $DIR）" >&2; exit 2 ;;
esac

case ${1:-} in
prepare)
    : "${CORE:?CORE 没给}"
    a shell mkdir -p "$DIR/home" "$DIR/data/config" "$DIR/tmp" "$DIR/work"
    a push "$CORE" "$DIR/liblitemiyu.so" >/dev/null
    a shell chmod 755 "$DIR/liblitemiyu.so"
    # 假密钥只是占位的字，走核心读密钥的正常路子（secrets.toml）。模型目录指到没人听的端口，免得核心去网上取。
    a shell "cat > $DIR/data/config/secrets.toml" <<EOF
fake-model = "placeholder-not-a-real-key"
EOF
    a shell "cat > $DIR/data/config/config.toml" <<EOF
[providers.fake]
driver = "openai-chat"
base_url = "http://127.0.0.1:$PORT/v1"
key = { secret = "fake-model" }

[providers.fake.models."m1"]
window = 128000
reasoning = ["low", "high"]

[providers.fake.models."m2"]
name = "模型二🙂"
window = 1500

[models]
chat = "fake/m1"

[models.catalog]
url = "http://127.0.0.1:9/api.json"
EOF
    a shell chmod 600 "$DIR/data/config/secrets.toml"
    a reverse "tcp:$PORT" "tcp:$PORT" >/dev/null
    echo "prepared $DIR (core $(wc -c < "$CORE") bytes, fake model port $PORT)"
    ;;
cleanup)
    a reverse --remove "tcp:$PORT" 2>/dev/null || true
    a shell rm -r "$DIR"
    a shell rmdir /data/local/tmp/lma 2>/dev/null || true
    echo "cleaned $DIR"
    ;;
*)
    echo "用法：$0 prepare|cleanup" >&2
    exit 2
    ;;
esac
