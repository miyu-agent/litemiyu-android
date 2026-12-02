#!/usr/bin/env python3
"""把 ELF 动态段里 DT_FLAGS_1 的 DF_1_PIE（0x08000000）这一位清掉，别的字节一个不动。

Android 7.x（API 24、25）的动态链接器不认这一位，每次加载都往标准错误写一句
`WARNING: linker: …: unsupported flags DT_FLAGS_1=0x8000001`。ld.lld 在 `-pie` 时总是设它，没有参数能关掉，
所以链接以后改文件。程序照旧是位置无关的（ELF 头的类型还是 DYN），这一位只是给加载器看的标记。

用法：clear-df1-pie.py <ELF 文件>      原地改。只认小端的 32 位、64 位 ELF。
    没有 DT_FLAGS_1，或者它本来就没有这一位：什么都不改，照样返回 0。
    改了以后核对：和改之前比，只有那一个 d_val 的字节不同。
"""
import struct
import sys

DT_NULL = 0
DT_FLAGS_1 = 0x6FFFFFFB
DF_1_PIE = 0x08000000
PT_DYNAMIC = 2


def fail(message):
    print(f"clear-df1-pie.py：{message}", file=sys.stderr)
    sys.exit(1)


def main():
    if len(sys.argv) != 2:
        fail("用法：clear-df1-pie.py <ELF 文件>")
    path = sys.argv[1]
    with open(path, "rb") as f:
        data = bytearray(f.read())
    before = bytes(data)
    if data[:4] != b"\x7fELF":
        fail(f"{path} 不是 ELF")
    klass, endian = data[4], data[5]
    if endian != 1:
        fail(f"{path} 不是小端（EI_DATA={endian}）")
    if klass == 1:  # 32 位
        e_phoff, = struct.unpack_from("<I", data, 0x1C)
        e_phentsize, e_phnum = struct.unpack_from("<HH", data, 0x2A)
        ph = "<IIIIIIII"  # p_type p_offset p_vaddr p_paddr p_filesz p_memsz p_flags p_align
        dyn, dyn_size = "<iI", 8
    elif klass == 2:  # 64 位
        e_phoff, = struct.unpack_from("<Q", data, 0x20)
        e_phentsize, e_phnum = struct.unpack_from("<HH", data, 0x36)
        ph = "<IIQQQQQQ"  # p_type p_flags p_offset p_vaddr p_paddr p_filesz p_memsz p_align
        dyn, dyn_size = "<qQ", 16
    else:
        fail(f"{path} 的 EI_CLASS={klass} 不认识")

    dynamic = None
    for i in range(e_phnum):
        fields = struct.unpack_from(ph, data, e_phoff + i * e_phentsize)
        if fields[0] != PT_DYNAMIC:
            continue
        if klass == 1:
            offset, filesz = fields[1], fields[4]
        else:
            offset, filesz = fields[2], fields[5]
        if dynamic is not None:
            fail(f"{path} 有不止一个 PT_DYNAMIC")
        dynamic = (offset, filesz)
    if dynamic is None:
        fail(f"{path} 没有 PT_DYNAMIC（不是动态链接的程序）")

    offset, filesz = dynamic
    found = None
    for at in range(offset, offset + filesz - dyn_size + 1, dyn_size):
        tag, val = struct.unpack_from(dyn, data, at)
        if tag == DT_NULL:
            break
        if tag == DT_FLAGS_1:
            if found is not None:
                fail(f"{path} 有不止一个 DT_FLAGS_1")
            found = (at, val)
    if found is None:
        print(f"{path}：没有 DT_FLAGS_1，不用改")
        return
    at, val = found
    if not val & DF_1_PIE:
        print(f"{path}：DT_FLAGS_1=0x{val:x}，本来就没有 DF_1_PIE，不用改")
        return
    new = val & ~DF_1_PIE
    value_at = at + dyn_size // 2
    struct.pack_into(dyn[0] + dyn[2], data, value_at, new)

    changed = [i for i in range(len(data)) if data[i] != before[i]]
    if not changed or min(changed) < value_at or max(changed) >= value_at + dyn_size // 2:
        fail(f"{path}：改动落在 d_val 以外（{changed[:8]}），不写回")
    with open(path, "r+b") as f:
        f.seek(value_at)
        f.write(data[value_at:value_at + dyn_size // 2])
    with open(path, "rb") as f:
        after = f.read()
    if after != bytes(data) or len(after) != len(before):
        fail(f"{path}：写回以后读出来的和预期的不一样")
    print(f"{path}：DT_FLAGS_1 0x{val:x} → 0x{new:x}（文件偏移 0x{value_at:x}，改了 {len(changed)} 个字节）")


main()
