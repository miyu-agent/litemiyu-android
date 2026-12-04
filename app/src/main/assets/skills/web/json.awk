# Flattens one JSON document into lines: <path> TAB <value>.
# Paths look like .result.content[0].text; values are decoded (\uXXXX becomes UTF-8),
# newlines inside a value become \037 (callers turn them back), tabs become spaces.
# Objects and arrays print nothing themselves; null, true, false and numbers print as written.
# Run with LC_ALL=C so that %c writes single bytes. Works with the awk of Android (toybox era
# one-true-awk), busybox, mawk and gawk.
BEGIN { RS = "\001"; doc = "" }
{ doc = doc (NR > 1 ? RS : "") $0 }
END {
    n = length(doc); pos = 1
    ws()
    if (pos <= n) value("")
}
function ws(    c) {
    while (pos <= n) {
        c = substr(doc, pos, 1)
        if (c == " " || c == "\t" || c == "\n" || c == "\r") pos++
        else break
    }
}
function value(path,    c, lit) {
    ws()
    c = substr(doc, pos, 1)
    if (c == "{") obj(path)
    else if (c == "[") arr(path)
    else if (c == "\"") emit(path, str())
    else {
        lit = ""
        while (pos <= n && index(",]} \t\r\n", substr(doc, pos, 1)) == 0) { lit = lit substr(doc, pos, 1); pos++ }
        if (lit == "") { pos = n + 1; return }   # not JSON: stop quietly
        emit(path, lit)
    }
}
function obj(path,    k, c) {
    pos++; ws()
    if (substr(doc, pos, 1) == "}") { pos++; return }
    while (pos <= n) {
        ws()
        if (substr(doc, pos, 1) != "\"") { pos = n + 1; return }
        k = str(); ws()
        pos++            # the colon
        value(path "." k); ws()
        c = substr(doc, pos, 1); pos++
        if (c != ",") return
    }
}
function arr(path,    i, c) {
    pos++; ws()
    if (substr(doc, pos, 1) == "]") { pos++; return }
    i = 0
    while (pos <= n) {
        value(path "[" i "]"); i++; ws()
        c = substr(doc, pos, 1); pos++
        if (c != ",") return
    }
}
# Reads a string starting at the opening quote; leaves pos after the closing quote.
function str(    out, c, e, cp, lo) {
    pos++; out = ""
    while (pos <= n) {
        c = substr(doc, pos, 1)
        if (c == "\"") { pos++; return out }
        if (c != "\\") { out = out c; pos++; continue }
        e = substr(doc, pos + 1, 1); pos += 2
        if (e == "n") out = out "\n"
        else if (e == "t") out = out "\t"
        else if (e == "r") out = out ""
        else if (e == "b" || e == "f") out = out " "
        else if (e == "u") {
            cp = hex(substr(doc, pos, 4)); pos += 4
            if (cp >= 55296 && cp <= 56319 && substr(doc, pos, 2) == "\\u") {
                lo = hex(substr(doc, pos + 2, 4))
                if (lo >= 56320 && lo <= 57343) { cp = 65536 + (cp - 55296) * 1024 + (lo - 56320); pos += 6 }
            }
            out = out utf8(cp)
        }
        else out = out e     # \" \\ \/
    }
    return out
}
function hex(s,    i, v, d) {
    v = 0; s = tolower(s)
    for (i = 1; i <= length(s); i++) {
        d = index("0123456789abcdef", substr(s, i, 1))
        if (d == 0) return 63   # '?'
        v = v * 16 + d - 1
    }
    return v
}
function utf8(cp) {
    if (cp < 32) return (cp == 10 ? "\n" : " ")
    if (cp < 128) return sprintf("%c", cp)
    if (cp < 2048) return sprintf("%c%c", 192 + int(cp / 64), 128 + cp % 64)
    if (cp >= 55296 && cp <= 57343) return "?"
    if (cp < 65536) return sprintf("%c%c%c", 224 + int(cp / 4096), 128 + int(cp / 64) % 64, 128 + cp % 64)
    return sprintf("%c%c%c%c", 240 + int(cp / 262144), 128 + int(cp / 4096) % 64, 128 + int(cp / 64) % 64, 128 + cp % 64)
}
function emit(path, v) {
    gsub(/\t/, " ", v); gsub(/\037/, " ", v); gsub(/\n/, "\037", v)
    print path "\t" v
}
