#!/bin/bash
# 把 LiteMiyu 的核心（litemiyu2 的 `lm2`）编成 Android 用的 liblitemiyu.so，核对后放到输出目录。
#
# 用法：tools/build-core.sh <核心的检出> <abi>…
#   abi：arm64-v8a、armeabi-v7a、x86_64、x86（可以写几个；写 all 是四个都编）。
#
# 环境变量：
#   ANDROID_NDK_HOME  NDK 的位置（必须有，用 r30 验过）。
#   CORE_OUT          输出目录，默认是这个仓库下的 build/core-out。下面是 <abi>/liblitemiyu.so，全部编好以后写 READY（提交号）。
#   CORE_API          最低的 API 级别，默认 24（和应用的 minSdk 一致）。
#   CARGO_HOME        cargo 的家，没设的是 $HOME/.cargo（依赖的源码在它的 registry/src 下面，要去掉的前缀从这里来）。
#   ALLOW_DIRTY=1     核心的检出有没提交的改动也编（READY 里提交号后面标 -dirty）。默认不许，免得提交号对不上内容。
#
# 每个 ABI 做的事：用 NDK 的 clang 当链接器编 release（`-z max-page-size=16384`），依赖和标准库的源码路径去掉编的人的家目录
# （`--remap-path-prefix`，不去的话崩溃时打的位置、`strings` 里都带着 `~/.cargo/registry/…`、`~/.rustup/…`），
# 再用 llvm-strip 去符号（profile 的 `strip = true` 交叉编到 Android 时留着 `.symtab`，所以这一遍要有），
# 清掉动态段里的 DF_1_PIE（Android 7.x 的链接器不认，每次起核心都在标准错误多一句警告，tools/clear-df1-pie.py），
# 再核对：ELF 类型是 DYN、解释器是系统的链接器、NEEDED 只有系统库、64 位的 LOAD 段对齐 16384、FLAGS_1 里没有 PIE。
# 任何一步不对就停下，输出目录里不留这个 ABI 的半成品。
#
# 这个脚本只管编，不限内存、不排队：在共用的机器上由调用的人套上自己的限制。
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
die() { echo "build-core.sh：$*" >&2; exit 1; }

[ $# -ge 2 ] || die "用法：build-core.sh <核心的检出> <abi>…（arm64-v8a armeabi-v7a x86_64 x86，或 all）"
core=$(cd "$1" && pwd) || die "核心的检出 $1 不存在"
shift
abis=("$@")
[ "${abis[*]}" = all ] && abis=(arm64-v8a armeabi-v7a x86_64 x86)

: "${ANDROID_NDK_HOME:?要设 ANDROID_NDK_HOME（NDK 的位置）}"
api=${CORE_API:-24}
out=${CORE_OUT:-$here/../build/core-out}
mkdir -p "$out"
out=$(cd "$out" && pwd)

host=$(uname -s | tr 'A-Z' 'a-z')-x86_64
bin=$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host/bin
readelf=$bin/llvm-readelf
[ -x "$readelf" ] || die "找不到 $readelf（ANDROID_NDK_HOME=$ANDROID_NDK_HOME）"

[ -f "$core/Cargo.toml" ] && [ -d "$core/crates/lm2" ] || die "$core 不像 litemiyu2 的检出（没有 crates/lm2）"
commit=$(git -C "$core" rev-parse HEAD)
if [ -n "$(git -C "$core" status --porcelain --untracked-files=no)" ]; then
    [ "${ALLOW_DIRTY:-}" = 1 ] || die "$core 有没提交的改动；要编就设 ALLOW_DIRTY=1"
    commit="$commit-dirty"
fi
echo "核心：$core，提交 $commit，最低 API $api，输出 $out"

# 源码路径里要去掉的本机前缀：cargo 的家里 registry/src 下每个索引目录一条，加上标准库源码（rust-src）的目录，
# 写成 `--remap-path-prefix=<目录>/=` 供 RUSTFLAGS 用。在核心的检出里问 rustc（工具链照检出的 rust-toolchain.toml 选）。
remap_flags() {
    local flags="" d sysroot std
    for d in "${CARGO_HOME:-$HOME/.cargo}"/registry/src/*/; do
        [ -d "$d" ] || continue
        flags="$flags --remap-path-prefix=${d%/}/="
    done
    sysroot=$(cd "$core" && rustc --print sysroot) || die "rustc --print sysroot 没成"
    std=$sysroot/lib/rustlib/src/rust
    [ -d "$std/library" ] || die "工具链里没有标准库的源码（$std）：要装 rust-src 组件"
    echo "$flags --remap-path-prefix=$std/= "
}
remap=$(remap_flags)
case $remap in *[![:graph:][:space:]]*) die "路径里有不能放进 RUSTFLAGS 的字符" ;; esac

# 一个 ABI 对应的 Rust 三元组和 NDK 里 clang 的前缀。
triple_of() {
    case $1 in
        arm64-v8a) echo "aarch64-linux-android aarch64-linux-android 64" ;;
        armeabi-v7a) echo "armv7-linux-androideabi armv7a-linux-androideabi 32" ;;
        x86_64) echo "x86_64-linux-android x86_64-linux-android 64" ;;
        x86) echo "i686-linux-android i686-linux-android 32" ;;
        *) return 1 ;;
    esac
}

# 核对一个编好的文件；不对就返回 1，并说哪里不对。
check() {
    # readelf 的输出先存下来再查：管道里 grep -q 提早退出，readelf 会收到 SIGPIPE，pipefail 下整条算失败。
    local f=$1 bits=$2 ok=0 head prog dyn needed bad align flags1
    head=$("$readelf" -h "$f"); prog=$("$readelf" -lW "$f"); dyn=$("$readelf" -dW "$f")
    grep -qE 'Type:[[:space:]]+DYN' <<< "$head" || { echo "  不对：ELF 类型不是 DYN"; ok=1; }
    case $bits in
        64) grep -qE 'Class:[[:space:]]+ELF64' <<< "$head" || { echo "  不对：不是 64 位"; ok=1; } ;;
        32) grep -qE 'Class:[[:space:]]+ELF32' <<< "$head" || { echo "  不对：不是 32 位"; ok=1; } ;;
    esac
    grep -qE 'interpreter: /system/bin/linker(64)?\]' <<< "$prog" || { echo "  不对：解释器不是 /system/bin/linker(64)"; ok=1; }
    needed=$(sed -nE 's/.*\(NEEDED\).*\[(.*)\].*/\1/p' <<< "$dyn")
    bad=$(grep -vxE 'libc\.so|libm\.so|libdl\.so|liblog\.so' <<< "$needed" || true)
    [ -z "$bad" ] || { echo "  不对：NEEDED 里有系统库以外的：$bad"; ok=1; }
    flags1=$(sed -nE 's/.*\(FLAGS_1\)[[:space:]]+//p' <<< "$dyn")
    if grep -qw PIE <<< "$flags1"; then echo "  不对：FLAGS_1 里还有 PIE"; ok=1; fi
    if [ "$bits" = 64 ]; then
        align=$(awk '$1 == "LOAD" {print $NF}' <<< "$prog" | sort -u)
        [ "$align" = 0x4000 ] || { echo "  不对：LOAD 段对齐是 ${align//$'\n'/ }，要 0x4000"; ok=1; }
    fi
    echo "  NEEDED：$(echo $needed)；FLAGS_1：$flags1"
    return $ok
}

for abi in "${abis[@]}"; do
    read -r triple cc_prefix bits < <(triple_of "$abi") || die "不认识的 ABI：$abi"
    cc=$bin/${cc_prefix}${api}-clang
    [ -x "$cc" ] || die "找不到 $cc"
    up=$(echo "$triple" | tr 'a-z-' 'A-Z_')
    low=$(echo "$triple" | tr '-' '_')
    echo "== $abi（$triple）"
    # 在检出里跑 cargo：工具链照检出的 rust-toolchain.toml 选（从别的目录用 --manifest-path 会落到默认的工具链上）。
    (cd "$core" && env "CARGO_TARGET_${up}_LINKER=$cc" \
        "CARGO_TARGET_${up}_RUSTFLAGS=-C link-arg=-Wl,-z,max-page-size=16384 $remap" \
        "CC_${low}=$cc" "AR_${low}=$bin/llvm-ar" \
        cargo build --release -p lm2 --target "$triple")
    built=$core/target/$triple/release/litemiyu
    mkdir -p "$out/$abi"
    tmp=$out/$abi/liblitemiyu.so.part
    "$bin/llvm-strip" --strip-all -o "$tmp" "$built"
    # 去净了再核对一遍：.symtab 或 .debug_* 还在就停。
    if "$readelf" -SW "$tmp" | grep -qE '[[:space:]]\.(symtab|debug_[a-z_]*)[[:space:]]'; then
        rm -f "$tmp"; die "$abi 去符号以后还有 .symtab 或 .debug_*"
    fi
    python3 -I "$here/clear-df1-pie.py" "$tmp"
    if ! check "$tmp" "$bits"; then
        rm -f "$tmp"
        die "$abi 核对不过，没有放进 $out/$abi"
    fi
    chmod 755 "$tmp"
    mv "$tmp" "$out/$abi/liblitemiyu.so"
    echo "$commit" > "$out/$abi/COMMIT"
    echo "  原样 $(stat -c %s "$built") 字节，放进去的 $(stat -c %s "$out/$abi/liblitemiyu.so") 字节"
done

# 同一个输出目录里的 ABI 可能是分几次编的：每个 ABI 记下自己的提交号（<abi>/COMMIT），READY 只在目录里所有 ABI 都是同一个
# 提交编的时候才写，不然去掉它，免得应用打包时把不同版本的核心混在一起。
rm -f "$out/READY"
mismatch=""
for d in "$out"/*/; do
    [ -f "$d/liblitemiyu.so" ] || continue
    abi=$(basename "$d")
    [ "$(cat "$d/COMMIT" 2>/dev/null)" = "$commit" ] || mismatch="$mismatch $abi"
done
if [ -n "$mismatch" ]; then
    echo "这一次编了：${abis[*]}（$commit）；目录里这几个 ABI 是别的提交编的：$mismatch。没有写 READY。" >&2
    exit 1
fi
echo "$commit" > "$out/READY"
echo "完成：$out/READY = $commit（这一次编了：${abis[*]}）"
