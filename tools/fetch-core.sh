#!/bin/sh
# 把编好的核心拷进 app/src/main/jniLibs/<abi>/liblitemiyu.so，供打包。jniLibs 在 .gitignore 里，核心的文件不进仓库。
#
# 用法：tools/fetch-core.sh
#   CORE_OUT  核心的输出目录，下面是 <abi>/liblitemiyu.so。默认 $HOME/.cache/litemiyu-android/core-out。
#
# 哪个 ABI 没有核心就说一声，接着拷别的；一个都没有时返回 1。
set -eu

CORE_OUT=${CORE_OUT:-$HOME/.cache/litemiyu-android/core-out}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
DEST=$ROOT/app/src/main/jniLibs
ABIS="arm64-v8a armeabi-v7a x86_64"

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
