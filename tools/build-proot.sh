#!/bin/bash
# 把 PRoot（termux 那一支，静态链进 talloc）编成 Android 用的两个文件，放进输出目录，供打包进 jniLibs：
#   <abi>/libproot.so         PRoot 本身（可执行文件，起名 lib….so 是为了让安装器解压到 nativeLibraryDir，那里的文件可以执行）
#   <abi>/libproot-loader.so  PRoot 的 loader：PRoot 让根文件系统里的程序先执行它，它再把程序映射进来跑
#
# 用法：
#   tools/build-proot.sh fetch <源码目录>          取源码：git clone PRoot 并检出 tools/proot/pin 里的提交，下载 talloc 并核对校验值
#   tools/build-proot.sh build <源码目录> <abi>…    编：abi 是 arm64-v8a、armeabi-v7a、x86_64（写 all 是三个都编）
#
# 环境变量：
#   ANDROID_NDK_HOME  NDK 的位置（必须有，用 r30 验过）。
#   PROOT_OUT         输出目录，默认是这个仓库下的 build/proot-out。全部编好以后写 READY（PRoot 的提交号和 talloc 的版本）。
#   PROOT_API         最低的 API 级别，默认 24（和应用的 minSdk 一致）。
#
# 不跑 PRoot 自带的 GNUmakefile（它会在源码目录里跑 git、awk 和探测程序）：这里照它的写法直接调 NDK 的 clang，
# 源码文件的清单从 GNUmakefile 的 OBJECTS 里读，loader 的地址和编译参数从 arch.h 里读（和 GNUmakefile 的做法一样）。
# 和 GNUmakefile 不一样的地方：
#   - 定义 PROOT_UNBUNDLE_LOADER：loader 不嵌进 PRoot，运行时由环境变量 PROOT_LOADER 指到 nativeLibraryDir 里的
#     libproot-loader.so。嵌进去的 loader 要先写到临时目录再执行，Android 10 起应用不能执行自己数据目录里的文件。
#   - 不带 32 位的 loader（loader32）：根文件系统和 PRoot 是同一个架构，用不上，省下一个文件。
#   - build.h 自己写：HAVE_PROCESS_VM、HAVE_SECCOMP_FILTER 在 API 24 的 bionic 上都有。
#   - aarch64 要的 loader-info.c（loader 里 pokedata_workaround 到 _start 的偏移）用 llvm-nm 算，不跑它的 gawk 脚本。
#   - 全部链接参数加 -z max-page-size=16384（16 KB 页的设备）。
#
# 这个脚本只管编，不限内存、不排队：在共用的机器上由调用的人套上自己的限制。
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
die() { echo "build-proot.sh：$*" >&2; exit 1; }
# shellcheck source=proot/pin
. "$here/proot/pin"

cmd=${1:-}
src=${2:-}
[ -n "$cmd" ] && [ -n "$src" ] || die "用法：build-proot.sh fetch <源码目录> | build <源码目录> <abi>…"
shift 2
talloc_tgz=$src/talloc-$TALLOC_VERSION.tar.gz

fetch() {
    mkdir -p "$src"
    if [ ! -d "$src/proot/.git" ]; then
        git clone --quiet "$PROOT_REPO" "$src/proot"
    fi
    git -C "$src/proot" -c advice.detachedHead=false checkout --quiet "$PROOT_COMMIT"
    if [ ! -f "$talloc_tgz" ]; then
        curl -sSfL -o "$talloc_tgz.part" "$TALLOC_URL"
        mv "$talloc_tgz.part" "$talloc_tgz"
    fi
    echo "$TALLOC_SHA256  $talloc_tgz" | sha256sum -c --quiet || die "talloc 的校验值不对：$talloc_tgz"
    echo "源码已备好：PRoot $PROOT_COMMIT，talloc $TALLOC_VERSION（$src）"
}

# 一个 ABI 对应的 clang 前缀、位数。
target_of() {
    case $1 in
        arm64-v8a) echo "aarch64-linux-android 64" ;;
        armeabi-v7a) echo "armv7a-linux-androideabi 32" ;;
        x86_64) echo "x86_64-linux-android 64" ;;
        *) return 1 ;;
    esac
}

build() {
    local abis=("$@")
    [ ${#abis[@]} -gt 0 ] || die "要写编哪几个 ABI"
    [ "${abis[*]}" = all ] && abis=(arm64-v8a armeabi-v7a x86_64)
    : "${ANDROID_NDK_HOME:?要设 ANDROID_NDK_HOME（NDK 的位置）}"
    local api=${PROOT_API:-24}
    local out=${PROOT_OUT:-$here/../build/proot-out}
    mkdir -p "$out"
    out=$(cd "$out" && pwd)
    local host bin
    host=$(uname -s | tr 'A-Z' 'a-z')-x86_64
    bin=$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$host/bin
    [ -x "$bin/llvm-readelf" ] || die "找不到 NDK 的工具（ANDROID_NDK_HOME=$ANDROID_NDK_HOME）"

    local proot=$src/proot
    [ "$(git -C "$proot" rev-parse HEAD)" = "$PROOT_COMMIT" ] || die "$proot 不在 pin 的提交 $PROOT_COMMIT 上；先跑 fetch"
    [ -z "$(git -C "$proot" status --porcelain)" ] || die "$proot 有改动或者多出来的文件"
    echo "$TALLOC_SHA256  $talloc_tgz" | sha256sum -c --quiet || die "talloc 的校验值不对：$talloc_tgz"

    # 源码文件的清单：GNUmakefile 里 OBJECTS += 到下一个空行之间的 *.o。
    local objects
    objects=$(sed -n '/^OBJECTS += \\$/,/^$/p' "$proot/src/GNUmakefile" | grep -oE '[a-z_0-9/-]+\.o')
    [ "$(echo "$objects" | wc -l)" -gt 50 ] || die "没从 GNUmakefile 读到源码清单"

    for abi in "${abis[@]}"; do
        local prefix bits
        read -r prefix bits < <(target_of "$abi") || die "不认识的 ABI：$abi"
        local cc=$bin/${prefix}${api}-clang
        [ -x "$cc" ] || die "找不到 $cc"
        local work=$out/$abi.work
        rm -rf "$work"
        mkdir -p "$work/talloc"
        tar -xzf "$talloc_tgz" -C "$work/talloc" --strip-components=1 "talloc-$TALLOC_VERSION/talloc.c" "talloc-$TALLOC_VERSION/talloc.h"
        echo "== $abi（$cc）"

        # arch.h 里给这个架构定的值（GNUmakefile 的 define_from_arch.h）。
        arch_value() { "$cc" -E -dM -DNO_LIBC_HEADER "$proot/src/arch.h" | awk -v k="$1" '$1 == "#define" && $2 == k {print $3}'; }
        local loader_address loader_cflags poke
        loader_address=$(arch_value LOADER_ADDRESS)
        loader_cflags=$(arch_value LOADER_ARCH_CFLAGS)
        poke=$(arch_value HAS_POKEDATA_WORKAROUND)
        [ -n "$loader_address" ] || die "arch.h 里没有 $abi 的 LOADER_ADDRESS"

        local page=(-Wl,-z,max-page-size=16384 -Wl,-z,noexecstack)
        local warn=(-Wall -Wextra)
        # 源码、工作目录的路径不进产物：PRoot 的断言和 talloc 的出错信息里带 __FILE__，不去掉的话编的人的家目录就留在 libproot.so 里。
        local nopath=("-ffile-prefix-map=$proot=proot" "-ffile-prefix-map=$work=build" "-ffile-prefix-map=$here=tools")
        local cppflags=(-D_FILE_OFFSET_BITS=64 -D_GNU_SOURCE "-DPROOT_UNBUNDLE_LOADER=\"/proot-loader-not-bundled\"" -I"$work" -I"$work/talloc" -I"$proot/src" "${nopath[@]}")

        cat > "$work/build.h" <<EOF
/* tools/build-proot.sh 写的（代替 GNUmakefile 生成的那一份）。 */
#ifndef BUILD_H
#define BUILD_H
#undef VERSION
#define VERSION "${PROOT_COMMIT:0:8}-litemiyu"
#define HAVE_PROCESS_VM
#define HAVE_SECCOMP_FILTER
#endif /* BUILD_H */
EOF

        # talloc：只编 talloc.c 这一个文件，replace.h 用 tools/proot/replace.h。
        local major minor release
        IFS=. read -r major minor release <<< "$TALLOC_VERSION"
        "$cc" -O2 -fPIC "${nopath[@]}" -I"$here/proot" -I"$work/talloc" \
            -DTALLOC_BUILD_VERSION_MAJOR="$major" -DTALLOC_BUILD_VERSION_MINOR="$minor" \
            -DTALLOC_BUILD_VERSION_RELEASE="$release" -c "$work/talloc/talloc.c" -o "$work/talloc/talloc.o"

        # loader：静态、不带 libc，链到 arch.h 给的地址。
        local lflags=(-fPIC -ffreestanding)
        [ -n "$loader_cflags" ] && lflags+=("$loader_cflags")
        mkdir -p "$work/loader"
        "$cc" "${cppflags[@]}" "${warn[@]}" -O2 "${lflags[@]}" -c "$proot/src/loader/loader.c" -o "$work/loader/loader.o"
        "$cc" "${cppflags[@]}" "${warn[@]}" -O2 "${lflags[@]}" -c "$proot/src/loader/assembly.S" -o "$work/loader/assembly.o"
        "$cc" -o "$work/loader/loader" "$work/loader/loader.o" "$work/loader/assembly.o" \
            -static -nostdlib -Wl,--build-id=none,-Ttext="$loader_address",--rosegment "${page[@]}"

        local extra=()
        if [ "$poke" = true ]; then
            local at_poke at_start
            at_poke=$("$bin/llvm-nm" "$work/loader/loader" | awk '$3 == "pokedata_workaround" {print $1}')
            at_start=$("$bin/llvm-nm" "$work/loader/loader" | awk '$3 == "_start" {print $1}')
            [ -n "$at_poke" ] && [ -n "$at_start" ] || die "$abi 的 loader 里找不到 pokedata_workaround 或 _start"
            printf '#include <unistd.h>\nconst ssize_t offset_to_pokedata_workaround=%d;\n' \
                $((0x$at_poke - 0x$at_start)) > "$work/loader/loader-info.c"
            extra+=("$work/loader/loader-info.c")
        fi

        # PRoot 本身。-include string.h：extension/ashmem_memfd/ashmem_memfd.c 用了 strcmp、memset 却没有包含 <string.h>，
        # NDK r30 的 clang 把隐式声明当错误（不改源码，补上这个头文件）。
        local objs=() o
        for o in $objects; do
            case $o in loader/*) continue ;; esac
            mkdir -p "$work/$(dirname "$o")"
            "$cc" "${cppflags[@]}" "${warn[@]}" -include string.h -O2 -c "$proot/src/${o%.o}.c" -o "$work/$o"
            objs+=("$work/$o")
        done
        "$cc" -o "$work/proot" "${objs[@]}" "${extra[@]}" "${cppflags[@]}" "$work/talloc/talloc.o" "${page[@]}"

        "$bin/llvm-strip" --strip-all -o "$work/libproot.so" "$work/proot"
        "$bin/llvm-strip" --strip-all -o "$work/libproot-loader.so" "$work/loader/loader"
        # 核对：两个文件里没有编的人的家目录、源码目录的字样。
        local f
        for f in "$work/libproot.so" "$work/libproot-loader.so"; do
            if grep -a -q -F -e "$HOME/" -e "$proot" -e "$work" "$f"; then die "$abi 的 $(basename "$f") 里还带着本机的路径"; fi
        done
        check "$bin" "$work/libproot.so" "$bits" dynamic
        check "$bin" "$work/libproot-loader.so" "$bits" static
        mkdir -p "$out/$abi"
        chmod 755 "$work/libproot.so" "$work/libproot-loader.so"
        mv "$work/libproot.so" "$work/libproot-loader.so" "$out/$abi/"
        echo "$PROOT_COMMIT talloc-$TALLOC_VERSION" > "$out/$abi/COMMIT"
        rm -rf "$work"
        echo "  libproot.so $(stat -c %s "$out/$abi/libproot.so") 字节，libproot-loader.so $(stat -c %s "$out/$abi/libproot-loader.so") 字节"
    done

    # 许可证原文：PRoot 的 COPYING（GPL-2.0-or-later）、talloc 的 LICENSE（LGPL-3.0-or-later），和取源码的地方，供「开源许可」页。
    mkdir -p "$out/licenses"
    cp "$proot/COPYING" "$out/licenses/proot-COPYING.txt"
    tar -xzf "$talloc_tgz" -O "talloc-$TALLOC_VERSION/LICENSE" > "$out/licenses/talloc-LICENSE.txt"
    printf 'PRoot %s\n  source: %s\n  commit: %s\ntalloc %s (statically linked into PRoot)\n  source: %s\n  sha256: %s\nBuilt with tools/build-proot.sh of LiteMiyu for Android.\n' \
        "${PROOT_COMMIT:0:8}" "$PROOT_REPO" "$PROOT_COMMIT" "$TALLOC_VERSION" "$TALLOC_URL" "$TALLOC_SHA256" > "$out/licenses/SOURCE.txt"

    rm -f "$out/READY"
    local d mismatch=""
    for d in "$out"/*/; do
        [ -f "$d/libproot.so" ] || continue
        [ "$(cat "$d/COMMIT")" = "$PROOT_COMMIT talloc-$TALLOC_VERSION" ] || mismatch="$mismatch $(basename "$d")"
    done
    [ -z "$mismatch" ] || die "这几个 ABI 是别的版本编的：$mismatch；没有写 READY"
    echo "$PROOT_COMMIT talloc-$TALLOC_VERSION" > "$out/READY"
    echo "完成：$out/READY"
}

# 核对一个编好的文件：位数对、64 位的 LOAD 段对齐 16384；PRoot 的解释器是系统的链接器、NEEDED 只有 libc 这些；loader 是静态的。
check() {
    local bin=$1 f=$2 bits=$3 kind=$4 head prog dyn ok=0
    head=$("$bin/llvm-readelf" -h "$f"); prog=$("$bin/llvm-readelf" -lW "$f"); dyn=$("$bin/llvm-readelf" -dW "$f")
    grep -qE "Class:[[:space:]]+ELF$bits" <<< "$head" || { echo "  不对：$f 不是 $bits 位"; ok=1; }
    if [ "$kind" = dynamic ]; then
        grep -qE 'interpreter: /system/bin/linker(64)?\]' <<< "$prog" || { echo "  不对：$f 的解释器不是系统的链接器"; ok=1; }
        local bad
        bad=$(sed -nE 's/.*\(NEEDED\).*\[(.*)\].*/\1/p' <<< "$dyn" | grep -vxE 'libc\.so|libm\.so|libdl\.so|liblog\.so' || true)
        [ -z "$bad" ] || { echo "  不对：$f 的 NEEDED 里有系统库以外的：$bad"; ok=1; }
    else
        if grep -q 'INTERP' <<< "$prog"; then echo "  不对：$f 不是静态的"; ok=1; fi
    fi
    if [ "$bits" = 64 ]; then
        local align
        align=$(awk '$1 == "LOAD" {print $NF}' <<< "$prog" | sort -u)
        [ "$align" = 0x4000 ] || { echo "  不对：$f 的 LOAD 段对齐是 ${align//$'\n'/ }，要 0x4000"; ok=1; }
    fi
    [ $ok = 0 ] || die "核对不过：$f"
}

case $cmd in
    fetch) fetch ;;
    build) build "$@" ;;
    *) die "第一个参数是 fetch 或 build" ;;
esac
