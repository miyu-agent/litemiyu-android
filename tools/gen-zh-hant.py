#!/usr/bin/env python3
"""从简体中文的资源生成繁体中文（台湾用词）的资源（docs/04-多语言.md「繁体怎么生成」）。由 tools/gen-zh-hant.sh 调。

用法：gen-zh-hant.py <应用模块的 src/main 目录> <修正表> [--out <目录>]
  --out 给了就把生成的东西写到那个目录下（同样的相对路径，检查用），不给就写回仓库。

做的事：
  1. res/values-zh-rCN/*.xml → res/values-b+zh+Hant/*.xml：只转 <string>、<plurals> 的 <item>、<string-array> 的 <item> 里的字，
     名字、属性、占位符（%1$s）、转义、<xliff:g> 里面的、注释都原样留着（转换只碰汉字，ASCII 一个不动）。
  2. res/raw/pulse.json、assets/linux/distros.json：每个 "zh" 旁边加（或者重写）一个 "zh-Hant"。
  3. 修正表（tools/zh-hant-overrides.txt）：opencc 转得不对的地方。三种行：
       ^ <简体的词> => <换成什么>         转换以前在简体里换（一个简体词对两个繁体词、opencc 分不开的：「预设」和「默认」都转成「預設」）。
       ~ <转出来的词> => <改成什么>       转换以后在所有转出来的字里换（XML 资源和两个 JSON 都算），照表里的先后。
       <条目名> = <这一条整个改成什么>     单独改一条，最后做。条目名：string 写 name；plurals 写 name#quantity；string-array 写
                                       name[序号]（从 0 数）。右边是原样的 XML 内容（要转义的照 Android 字符串资源的写法）；
                                       带 <xliff:g> 的条目别用这一种（只换得掉第一段字），用 ~。
     以 # 开头的行和空行不管。修正表里有、资源里没有的条目名报错（免得条目改名以后修正悄悄失效）。
转换用 `opencc -c s2twp`（简体 → 台湾正体，带台湾的常用词）。
"""
import json
import os
import re
import subprocess
import sys

SEP = "\n@@SEG@@\n"
HEADER = "<!-- 生成的文件：tools/gen-zh-hant.sh 照 values-zh-rCN 和 tools/zh-hant-overrides.txt 生成，不要手改。 -->\n"
TOKEN = re.compile(r"<!--.*?-->|<[^>]+>|[^<]+", re.S)


def opencc(texts):
    if not texts:
        return []
    out = subprocess.run(["opencc", "-c", "s2twp"], input=SEP.join(fix(t, PRE) for t in texts), capture_output=True, text=True, check=True).stdout
    parts = out.split(SEP)
    if len(parts) != len(texts):
        sys.exit("gen-zh-hant: opencc 改动了分隔符，段数对不上")
    return parts


def read_overrides(path):
    entries, phrases, pre = {}, [], []
    with open(path, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.rstrip("\n")
            if not line.strip() or line.lstrip().startswith("#"):
                continue
            if line.startswith("~") or line.startswith("^"):
                a, sep, b = line[1:].partition("=>")
                if not sep or not a.strip():
                    sys.exit(f"gen-zh-hant: 修正表第 {n} 行看不懂：{line}")
                (phrases if line.startswith("~") else pre).append((a.strip(), b.strip()))
            else:
                a, sep, b = line.partition(" = ")
                if not sep or not a.strip():
                    sys.exit(f"gen-zh-hant: 修正表第 {n} 行看不懂：{line}")
                entries[a.strip()] = b.strip()
    return entries, phrases, pre


PRE = []


def fix(text, phrases):
    for a, b in phrases:
        text = text.replace(a, b)
    return text


def convert_xml(src, phrases, entries, used):
    """转一个资源文件：交回生成的内容。"""
    tokens = TOKEN.findall(src)
    if "".join(tokens) != src:
        sys.exit("gen-zh-hant: 拆不开的 XML")
    # 先找出要转的字（在 string/item 里、不在 xliff:g 里）
    keys = [None] * len(tokens)  # 每段字属于哪个条目
    name, array, count, quantity, depth, xliff = None, None, 0, None, 0, 0
    for i, t in enumerate(tokens):
        if t.startswith("<!--"):
            continue
        if t.startswith("<"):
            tag = re.match(r"</?\s*([\w:.-]+)", t)
            tag = tag.group(1) if tag else ""
            closing = t.startswith("</")
            selfclose = t.endswith("/>")
            attr = dict(re.findall(r'([\w:]+)\s*=\s*"([^"]*)"', t))
            if tag in ("string-array", "plurals") and not closing:
                array, count = attr.get("name"), 0
            elif tag in ("string-array", "plurals") and closing:
                array = None
            elif tag == "string" and not closing and not selfclose:
                name, depth = attr.get("name"), 1
            elif tag == "string" and closing:
                name, depth = None, 0
            elif tag == "item" and not closing and not selfclose and array is not None:
                q = attr.get("quantity")
                name, depth = (f"{array}#{q}" if q else f"{array}[{count}]"), 1
                count += 1
            elif tag == "item" and closing:
                name, depth = None, 0
            elif tag == "xliff:g":
                xliff += -1 if closing else (0 if selfclose else 1)
            continue
        if name is not None and depth and not xliff:
            keys[i] = name
    idx = [i for i, k in enumerate(keys) if k is not None]
    for i, t in zip(idx, opencc([tokens[i] for i in idx])):
        tokens[i] = fix(t, phrases)
    # 逐条的修正：这个条目的第一段字换成修正的内容，同一条目里别的（字、标签）去掉
    out, i = [], 0
    names_here = set()
    while i < len(tokens):
        k = keys[i]
        if k is not None:
            names_here.add(k)
        if k is not None and k in entries:
            used.add(k)
            out.append(entries[k])
            # 跳到这个条目的结束标签
            j = i + 1
            while j < len(tokens) and not re.match(r"</\s*(string|item)\s*>", tokens[j]):
                j += 1
            i = j
            continue
        out.append(tokens[i])
        i += 1
    text = "".join(out)
    # 头上加一行说明（在 <?xml ?> 后面）
    m = re.match(r"(<\?xml[^>]*\?>\n)", text)
    return (m.group(1) + HEADER + text[m.end():]) if m else HEADER + text, names_here


def add_hant(obj, phrases, found):
    """JSON 里每个带 "zh" 的对象加上 "zh-Hant"（放在 "zh" 后面）。"""
    if isinstance(obj, list):
        return [add_hant(x, phrases, found) for x in obj]
    if not isinstance(obj, dict):
        return obj
    out = {}
    for k, v in obj.items():
        if k == "zh-Hant":
            continue
        out[k] = add_hant(v, phrases, found)
        if k == "zh":
            found.append((out, v))
            out["zh-Hant"] = None  # 先占位，下面统一转
    return out


def convert_json(raw, phrases):
    found = []
    obj = add_hant(json.loads(raw), phrases, found)
    flat = []
    for _, v in found:
        flat.extend(v if isinstance(v, list) else [v])
    conv = iter(fix(t, phrases) for t in opencc(flat))
    for o, v in found:
        o["zh-Hant"] = [next(conv) for _ in v] if isinstance(v, list) else next(conv)
    return json.dumps(obj, ensure_ascii=False, indent=2) + "\n"


def main():
    args = sys.argv[1:]
    out_dir = None
    if "--out" in args:
        k = args.index("--out")
        out_dir = args[k + 1]
        del args[k:k + 2]
    main_dir, overrides = args
    entries, phrases, pre = read_overrides(overrides)
    PRE.extend(pre)
    src_dir = os.path.join(main_dir, "res", "values-zh-rCN")
    dst_rel = os.path.join("res", "values-b+zh+Hant")
    base = out_dir or main_dir
    os.makedirs(os.path.join(base, dst_rel), exist_ok=True)
    used, names = set(), set()
    for fn in sorted(os.listdir(src_dir)):
        if not fn.endswith(".xml"):
            continue
        with open(os.path.join(src_dir, fn), encoding="utf-8") as f:
            text, here = convert_xml(f.read(), phrases, entries, used)
        names |= here
        with open(os.path.join(base, dst_rel, fn), "w", encoding="utf-8") as f:
            f.write(text)
    unknown = sorted(set(entries) - names)
    if unknown:
        sys.exit("gen-zh-hant: 修正表里有、资源里没有的条目：" + "、".join(unknown))
    for rel in (os.path.join("res", "raw", "pulse.json"), os.path.join("assets", "linux", "distros.json")):
        with open(os.path.join(main_dir, rel), encoding="utf-8") as f:
            text = convert_json(f.read(), phrases)
        dst = os.path.join(base, rel)
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        with open(dst, "w", encoding="utf-8") as f:
            f.write(text)


if __name__ == "__main__":
    main()
