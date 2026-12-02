#!/bin/sh
# 把编好的核心拷进 app/src/main/jniLibs/<abi>/liblitemiyu.so，供打包。jniLibs 在 .gitignore 里，核心的文件不进仓库。
#
# 用法：tools/fetch-core.sh
#   CORE_OUT  核心的输出目录，下面是 <abi>/liblitemiyu.so。默认 $HOME/.cache/litemiyu-android/core-out。
#
# 仓库根目录的 core.pin 写着这个应用要用的核心的提交号（一行，完整的 40 位）。CORE_OUT/READY 的第一行是编出
# CORE_OUT 里那几个核心的提交号；两者不一样时报错停下，什么都不拷，免得把别的版本的核心打进包里。
#
# 哪个 ABI 没有核心就说一声，接着拷别的；一个都没有时返回 1。
set -eu

CORE_OUT=${CORE_OUT:-$HOME/.cache/litemiyu-android/core-out}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
DEST=$ROOT/app/src/main/jniLibs
ABIS="arm64-v8a armeabi-v7a x86_64"

pin=$(head -n 1 "$ROOT/core.pin" | tr -d '[:space:]')
case $pin in
    *[!0-9a-f]* | "") echo "core.pin 的第一行不是提交号：「$pin」" >&2; exit 1 ;;
esac
[ "${#pin}" -eq 40 ] || { echo "core.pin 要写完整的 40 位提交号（现在是 ${#pin} 位）" >&2; exit 1; }
if [ ! -f "$CORE_OUT/READY" ]; then
    echo "$CORE_OUT/READY 不存在，不知道 CORE_OUT 里的核心是哪个提交编的，不拷" >&2
    exit 1
fi
ready=$(head -n 1 "$CORE_OUT/READY" | tr -d '[:space:]')
if [ "$ready" != "$pin" ]; then
    echo "CORE_OUT 里的核心是 $ready 编的，core.pin 要的是 $pin，不拷" >&2
    exit 1
fi
echo "核心的提交号和 core.pin 一致：$pin"

copied=0
for abi in $ABIS; do
    src=$CORE_OUT/$abi/liblitemiyu.so
    if [ -f "$src" ]; then
        mkdir -p "$DEST/$abi"
        cp "$src" "$DEST/$abi/liblitemiyu.so"
        echo "$abi：已拷贝（$(wc -c < "$src") 字节）"
        copied=$((copied + 1))
    else
        # 上一次拷进来的旧核心留着会被打进包里，和这一次的对不上，所以删掉。
        if [ -f "$DEST/$abi/liblitemiyu.so" ]; then
            rm "$DEST/$abi/liblitemiyu.so"
            echo "$abi：$src 不存在，删掉了 jniLibs 里上一次拷进来的旧核心" >&2
        else
            echo "$abi：$src 不存在，这个 ABI 的包里没有核心" >&2
        fi
    fi
done

if [ "$copied" -eq 0 ]; then
    echo "一个核心都没有拷到（CORE_OUT=$CORE_OUT）" >&2
    exit 1
fi
