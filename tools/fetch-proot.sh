#!/bin/sh
# 把编好的 PRoot（tools/build-proot.sh 的输出）拷进 app/src/main/jniLibs/<abi>/，供打包：libproot.so、libproot-loader.so。
# jniLibs 在 .gitignore 里，这两个文件不进仓库。
#
# 用法：tools/fetch-proot.sh
#   PROOT_OUT  PRoot 的输出目录，默认 $HOME/.cache/litemiyu-android/proot-out。
#
# PROOT_OUT/READY 写着编它的 PRoot 提交号和 talloc 的版本，要和 tools/proot/pin 一致，不一致时什么都不拷。
# 哪个 ABI 没有就说一声、删掉 jniLibs 里上一次拷进来的旧文件，接着拷别的；一个都没有时返回 1。
set -eu

PROOT_OUT=${PROOT_OUT:-$HOME/.cache/litemiyu-android/proot-out}
ROOT=$(cd "$(dirname "$0")/.." && pwd)
DEST=$ROOT/app/src/main/jniLibs
ABIS="arm64-v8a armeabi-v7a x86_64"
FILES="libproot.so libproot-loader.so"

# shellcheck source=proot/pin
. "$ROOT/tools/proot/pin"
want="$PROOT_COMMIT talloc-$TALLOC_VERSION"
if [ ! -f "$PROOT_OUT/READY" ]; then
    echo "$PROOT_OUT/READY 不存在，不知道里面的 PRoot 是哪个版本编的，不拷" >&2
    exit 1
fi
ready=$(head -n 1 "$PROOT_OUT/READY")
if [ "$ready" != "$want" ]; then
    echo "PROOT_OUT 里的是「$ready」，tools/proot/pin 要的是「$want」，不拷" >&2
    exit 1
fi

copied=0
for abi in $ABIS; do
    if [ -f "$PROOT_OUT/$abi/libproot.so" ] && [ -f "$PROOT_OUT/$abi/libproot-loader.so" ]; then
        mkdir -p "$DEST/$abi"
        for f in $FILES; do
            cp "$PROOT_OUT/$abi/$f" "$DEST/$abi/$f"
        done
        echo "$abi：已拷贝（$(wc -c < "$PROOT_OUT/$abi/libproot.so") + $(wc -c < "$PROOT_OUT/$abi/libproot-loader.so") 字节）"
        copied=$((copied + 1))
    else
        for f in $FILES; do
            if [ -f "$DEST/$abi/$f" ]; then
                rm "$DEST/$abi/$f"
                echo "$abi：删掉了 jniLibs 里上一次拷进来的 $f" >&2
            fi
        done
        echo "$abi：$PROOT_OUT 里没有，这个 ABI 的包里没有 PRoot" >&2
    fi
done
[ "$copied" -gt 0 ] || { echo "一个都没有拷到（PROOT_OUT=$PROOT_OUT）" >&2; exit 1; }

# 许可证原文进 res/raw（进仓库，「开源许可」页显示）：PRoot 是 GPL-2.0-or-later，talloc 是 LGPL-3.0-or-later，
# LGPL-3.0 是在 GPL-3.0 上加的许可，所以 GPL-3.0 的原文也带上（从 SPDX 的许可证文本取：GPL3_TEXT 指定，默认系统的那一份）。
RAW=$ROOT/app/src/main/res/raw
GPL3_TEXT=${GPL3_TEXT:-/usr/share/licenses/spdx/GPL-3.0-only.txt}
[ -f "$GPL3_TEXT" ] || { echo "找不到 GPL-3.0 的原文 $GPL3_TEXT（设 GPL3_TEXT）" >&2; exit 1; }
cp "$PROOT_OUT/licenses/proot-COPYING.txt" "$RAW/license_proot.txt"
cp "$PROOT_OUT/licenses/talloc-LICENSE.txt" "$RAW/license_talloc.txt"
cp "$GPL3_TEXT" "$RAW/license_gpl_3.txt"
cp "$PROOT_OUT/licenses/SOURCE.txt" "$RAW/licenses_proot_source.txt"
echo "许可证原文已拷进 $RAW"
