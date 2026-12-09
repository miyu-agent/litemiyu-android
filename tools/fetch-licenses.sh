#!/bin/sh
# 把「开源许可」页要显示的许可证原文拷进 app/src/main/res/raw/，供打包。拷出来的文件进仓库；换了核心（core.pin）以后重跑一次。
#
# 用法：tools/fetch-licenses.sh
#   LITEMIYU2_REPO  核心仓库的检出（只读：只用 git show 读 core.pin 那个提交里的文件）。默认 ../litemiyu2。
#   CARGO_HOME      cargo 的目录，webpki-roots 的源码包从它的下载缓存里取。默认 ~/.cargo。
#
# 拷的东西和来源：
#   licenses_core.txt               核心仓库 core.pin 那个提交的 THIRD-PARTY-LICENSES.txt，原样
#   license_cdla_permissive_2.txt   webpki-roots（版本照核心的 Cargo.lock）的 LICENSE，从 crates.io 下载的源码包里取，
#                                   取之前核对源码包的 sha256 和 Cargo.lock 里的 checksum 一样
#   license_apache_2.txt            Apache-2.0 原文：核心的清单里第一份（第 7～208 行），核对 md5 是 apache.org 那份
#                                   LICENSE-2.0.txt 的 3b83ef96387f14655fc854ddc3c6bd57
#   license_app.txt                 本仓库的 LICENSE（AGPL-3.0-only），原样；核心自己的许可证（AGPL-3.0-or-later）原文和它一样，许可页共用
#   values/licenses_origin.xml      上面两样的来处（核心的提交号、webpki-roots 的版本），关于页显示
# 应用自己用的依赖的清单（licenses_app_deps.txt）由 tools/list-app-deps.py 另写。
set -eu

ROOT=$(cd "$(dirname "$0")/.." && pwd)
CORE=${LITEMIYU2_REPO:-$ROOT/../litemiyu2}
CARGO_HOME=${CARGO_HOME:-$HOME/.cargo}
RAW=$ROOT/app/src/main/res/raw
mkdir -p "$RAW"

pin=$(head -n 1 "$ROOT/core.pin" | tr -d '[:space:]')
git -C "$CORE" cat-file -e "$pin^{commit}" || { echo "核心仓库 $CORE 里没有提交 $pin" >&2; exit 1; }

git -C "$CORE" show "$pin:THIRD-PARTY-LICENSES.txt" > "$RAW/licenses_core.txt"

lock=$(git -C "$CORE" show "$pin:Cargo.lock")
ver=$(printf '%s\n' "$lock" | awk '/^name = "webpki-roots"$/ { getline; sub(/^version = "/, ""); sub(/"$/, ""); print; exit }')
sum=$(printf '%s\n' "$lock" | awk '/^name = "webpki-roots"$/ { getline; getline; getline; sub(/^checksum = "/, ""); sub(/"$/, ""); print; exit }')
[ -n "$ver" ] && [ -n "$sum" ] || { echo "核心的 Cargo.lock 里找不到 webpki-roots" >&2; exit 1; }
crate=$(find "$CARGO_HOME/registry/cache" -name "webpki-roots-$ver.crate" | head -n 1)
[ -n "$crate" ] || { echo "cargo 的缓存里没有 webpki-roots-$ver.crate（先在核心仓库里编一次 Android 的核心）" >&2; exit 1; }
got=$(sha256sum "$crate" | cut -d ' ' -f 1)
[ "$got" = "$sum" ] || { echo "webpki-roots-$ver.crate 的 sha256 是 $got，Cargo.lock 写的是 $sum" >&2; exit 1; }
tar -xzOf "$crate" "webpki-roots-$ver/LICENSE" > "$RAW/license_cdla_permissive_2.txt"
grep -q 'Community Data License Agreement - Permissive - Version 2.0' "$RAW/license_cdla_permissive_2.txt" ||
    { echo "webpki-roots-$ver 的 LICENSE 不是 CDLA-Permissive-2.0" >&2; exit 1; }

sed -n 7,208p "$RAW/licenses_core.txt" > "$RAW/license_apache_2.txt"
md5=$(md5sum "$RAW/license_apache_2.txt" | cut -d ' ' -f 1)
[ "$md5" = 3b83ef96387f14655fc854ddc3c6bd57 ] ||
    { echo "核心清单第 7～208 行不是 Apache-2.0 的原文了（md5 $md5），改这个脚本取原文的位置" >&2; exit 1; }

cp "$ROOT/LICENSE" "$RAW/license_app.txt"

# 「开源许可」里核心自己那一项写的是「AGPL 3.0 或更高版本」、原文共用应用的 license_app（LicensesPage.kt）：核心换了许可证或者
# 原文不一样了，停下来改那一项，不悄悄写错
spdx=$(git -C "$CORE" show "$pin:Cargo.toml" | awk -F'"' '/^license = / { print $2; exit }')
[ "$spdx" = AGPL-3.0-or-later ] ||
    { echo "核心 Cargo.toml 的 license 是「$spdx」，许可页里核心那一项写的是 AGPL-3.0-or-later，先改那一项（strings 的 license_core_self_note）" >&2; exit 1; }
git -C "$CORE" show "$pin:LICENSE" | cmp -s - "$ROOT/LICENSE" ||
    { echo "核心的 LICENSE 和应用的不是同一份原文了，许可页里核心那一项不能再共用 license_app" >&2; exit 1; }

cat > "$ROOT/app/src/main/res/values/licenses_origin.xml" <<EOF
<?xml version="1.0" encoding="utf-8"?>
<!-- tools/fetch-licenses.sh 写的，不要手改：许可证原文从哪儿拷的。 -->
<resources>
    <string name="licenses_core_commit" translatable="false">$pin</string>
    <string name="licenses_webpki_version" translatable="false">$ver</string>
</resources>
EOF
echo "已拷：核心 ${pin%"${pin#???????}"} 的第三方清单、webpki-roots $ver 的 CDLA-Permissive-2.0、Apache-2.0、AGPL-3.0"
