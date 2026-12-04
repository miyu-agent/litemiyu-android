# HTML helpers for web.sh. Run with LC_ALL=C (byte semantics).
#   -v mode=text  page to plain text: first line "TITLE<TAB><title>", then the text. Scripts, styles,
#                 navigation, headers, footers and forms are dropped; the first <main> wins, else the
#                 only <article>, else <body>.
#   -v mode=ddg   DuckDuckGo HTML results: one "title<TAB>url<TAB>snippet" line per result.
#   -v mode=bing  Bing results, same shape.
BEGIN { RS = "\001"; doc = "" }
{ doc = doc (NR > 1 ? RS : "") $0 }
END {
    gsub(/\r/, "", doc)
    if (mode == "ddg") ddg()
    else if (mode == "bing") bing()
    else text()
}

function ci(s,    i, c, out) {
    out = ""
    for (i = 1; i <= length(s); i++) {
        c = substr(s, i, 1)
        out = out (c ~ /[a-z]/ ? "[" c toupper(c) "]" : c)
    }
    return out
}
# Index of the first "<tag" (followed by space, '>' or '/') in low at or after from, 0 if none.
function opening(low, tag, from,    rest, i, c, at) {
    at = from
    while (1) {
        rest = substr(low, at)
        i = index(rest, "<" tag)
        if (i == 0) return 0
        c = substr(rest, i + length(tag) + 1, 1)
        if (c == " " || c == ">" || c == "/" || c == "\n" || c == "\t") return at + i - 1
        at = at + i + length(tag)
    }
}
# Removes every <tag ...> ... </tag> block (not nested-aware: the first closing tag ends it).
function drop(tag,    low, s, rest, e, shut) {
    low = tolower(doc)
    while ((s = opening(low, tag, 1)) > 0) {
        rest = substr(low, s)
        e = index(rest, "</" tag)
        if (e == 0) { doc = substr(doc, 1, s - 1); return }
        shut = index(substr(rest, e), ">")
        e = s + e - 1 + shut
        doc = substr(doc, 1, s - 1) " " substr(doc, e)
        low = substr(low, 1, s - 1) " " substr(low, e)
    }
}
# The inside of the first <tag>...</tag>, or "" when there is none.
function inner(tag, nth,    low, s, gt, e, k) {
    low = tolower(doc); s = 0
    for (k = 1; k <= nth; k++) {
        s = opening(low, tag, s + 1)
        if (s == 0) return ""
    }
    gt = index(substr(low, s), ">")
    if (gt == 0) return ""
    s = s + gt
    e = index(substr(low, s), "</" tag)
    return e == 0 ? substr(doc, s) : substr(doc, s, e - 1)
}
function count(tag,    low, s, k) {
    low = tolower(doc); s = 0; k = 0
    while ((s = opening(low, tag, s + 1)) > 0) k++
    return k
}
function utf8(cp) {
    if (cp < 32) return " "
    if (cp < 128) return sprintf("%c", cp)
    if (cp < 2048) return sprintf("%c%c", 192 + int(cp / 64), 128 + cp % 64)
    if (cp >= 55296 && cp <= 57343) return "?"
    if (cp < 65536) return sprintf("%c%c%c", 224 + int(cp / 4096), 128 + int(cp / 64) % 64, 128 + cp % 64)
    if (cp < 1114112) return sprintf("%c%c%c%c", 240 + int(cp / 262144), 128 + int(cp / 4096) % 64, 128 + int(cp / 64) % 64, 128 + cp % 64)
    return "?"
}
function num(s, base,    i, v, d, digits) {
    digits = "0123456789abcdef"; v = 0; s = tolower(s)
    for (i = 1; i <= length(s); i++) {
        d = index(digits, substr(s, i, 1))
        if (d == 0 || d > base) return -1
        v = v * base + d - 1
    }
    return v
}
function entities(s,    out, i, rest, semi, name, cp) {
    if (index(s, "&") == 0) return s
    out = ""
    while ((i = index(s, "&")) > 0) {
        out = out substr(s, 1, i - 1)
        rest = substr(s, i + 1)
        semi = index(rest, ";")
        name = semi > 0 && semi <= 10 ? substr(rest, 1, semi - 1) : ""
        cp = -1
        if (name ~ /^#[0-9]+$/) cp = num(substr(name, 2), 10)
        else if (name ~ /^#[xX][0-9a-fA-F]+$/) cp = num(substr(name, 3), 16)
        if (cp >= 0) { out = out utf8(cp); s = substr(rest, semi + 1); continue }
        if (name == "amp") out = out "&"
        else if (name == "lt") out = out "<"
        else if (name == "gt") out = out ">"
        else if (name == "quot") out = out "\""
        else if (name == "apos") out = out "'"
        else if (name == "nbsp") out = out " "
        else if (name == "mdash") out = out "\342\200\224"
        else if (name == "ndash") out = out "\342\200\223"
        else if (name == "hellip") out = out "\342\200\246"
        else if (name == "copy") out = out "\302\251"
        else { out = out "&"; s = rest; continue }
        s = substr(rest, semi + 1)
    }
    return out s
}
function squeeze(s) {
    gsub(/[ \t\n]+/, " ", s); sub(/^ /, "", s); sub(/ $/, "", s)
    return s
}
function strip(s) {
    gsub(/<[^>]*>/, "", s)
    return squeeze(entities(s))
}

function text(    title, body, t, blocks, k, lines, n, i, line, out) {
    title = strip(inner("title", 1))
    gsub(/<!--([^-]|-[^-]|--+[^->])*--+>/, " ", doc)
    split("script style noscript svg template iframe head nav header footer form aside select button", blocks, " ")
    for (k = 1; k in blocks; k++) drop(blocks[k])
    body = inner("main", 1)
    if (body == "" && count("article") == 1) body = inner("article", 1)
    if (body == "") { body = inner("body", 1); if (body == "") body = doc }
    doc = body
    gsub("<" ci("h") "[1-6][^>]*>", "\n\n## ", doc)
    gsub("<" ci("li") "([ \t\n][^>]*)?>", "\n- ", doc)
    gsub("<(/?)(" ci("p") "|" ci("div") "|" ci("br") "|" ci("tr") "|" ci("section") "|" ci("table") "|" ci("ul") "|" ci("ol") "|" ci("pre") "|" ci("blockquote") "|" ci("dt") "|" ci("dd") "|" ci("hr") "|" ci("/h") "[1-6])([ \t\n/][^>]*)?>", "\n", doc)
    gsub("<(" ci("td") "|" ci("th") ")([ \t\n][^>]*)?>", " | ", doc)
    gsub(/<[^>]*>/, "", doc)
    doc = entities(doc)
    gsub(/\t/, " ", doc)
    n = split(doc, lines, "\n"); out = ""; blank = 1
    for (i = 1; i <= n; i++) {
        line = lines[i]
        gsub(/ +/, " ", line); sub(/^ /, "", line); sub(/ $/, "", line)
        # Empty lines are dropped; a heading gets one blank line before it.
        if (line == "" || line == "-" || line == "|" || line == "##") continue
        if (line ~ /^## / && out != "") out = out "\n"
        out = out line "\n"
    }
    print "TITLE\t" title
    printf "%s", out
}

function attr(tag, name,    low, i, q, rest, e) {
    low = tolower(tag)
    i = index(low, " " name "=")
    if (i == 0) return ""
    rest = substr(tag, i + length(name) + 2)
    q = substr(rest, 1, 1)
    if (q == "\"" || q == "'") { e = index(substr(rest, 2), q); return e ? substr(rest, 2, e - 1) : "" }
    e = match(rest, /[ >]/)
    return e ? substr(rest, 1, e - 1) : rest
}
function pct(s,    out, i, c, v) {
    out = ""
    for (i = 1; i <= length(s); i++) {
        c = substr(s, i, 1)
        if (c == "%" && (v = num(substr(s, i + 1, 2), 16)) >= 0 && length(substr(s, i + 1, 2)) == 2) { out = out sprintf("%c", v); i += 2 }
        else if (c == "+") out = out " "
        else out = out c
    }
    return out
}
function b64url(s,    abc, out, i, bits, nbits, d) {
    abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    out = ""; bits = 0; nbits = 0
    for (i = 1; i <= length(s); i++) {
        d = index(abc, substr(s, i, 1))
        if (d == 0) break
        bits = bits * 64 + d - 1; nbits += 6
        if (nbits >= 8) { nbits -= 8; out = out sprintf("%c", int(bits / 2 ^ nbits)); bits = bits % (2 ^ nbits) }
    }
    return out
}
function param(url, key,    q, parts, k, n) {
    q = url; sub(/^[^?]*\?/, "", q); gsub(/&amp;/, "\\&", q)
    n = split(q, parts, "&")
    for (k = 1; k <= n; k++) if (index(parts[k], key "=") == 1) return substr(parts[k], length(key) + 2)
    return ""
}
function row(title, url, snippet) {
    title = strip(title); snippet = strip(snippet)
    if (title != "" && url ~ /^https?:\/\//) print title "\t" url "\t" snippet
}

function ddg(    low, at, s, tagend, tag, e, title, url, u, snip, next_at, sn) {
    low = tolower(doc); at = 1
    while ((s = index(substr(low, at), "class=\"result__a\"")) > 0) {
        s = at + s - 1
        tag = substr(doc, 1, s); sub(/.*</, "<", tag)
        tagend = index(substr(doc, s), ">"); tag = tag substr(doc, s, tagend - 1)
        e = index(substr(low, s + tagend), "</a>")
        title = substr(doc, s + tagend, e - 1)
        url = entities(attr(tag, "href"))
        if (url ~ /^\/\//) url = "https:" url
        u = param(url, "uddg"); if (u != "") url = pct(u)
        next_at = index(substr(low, s + tagend), "class=\"result__a\"")
        next_at = next_at ? s + tagend + next_at - 1 : length(low) + 1
        snip = ""
        sn = index(substr(low, s, next_at - s), "class=\"result__snippet\"")
        if (sn > 0) {
            sn = s + sn - 1
            tagend = index(substr(doc, sn), ">")
            e = index(substr(low, sn + tagend), "</a>")
            if (e == 0) e = index(substr(low, sn + tagend), "</td>")
            snip = substr(doc, sn + tagend, e - 1)
        }
        row(title, url, snip)
        at = next_at
    }
}

function bing(    low, at, s, end, item, ilow, h, a, tagend, tag, e, title, url, u, cap, snip) {
    low = tolower(doc); at = 1
    while ((s = index(substr(low, at), "<li class=\"b_algo\"")) > 0) {
        s = at + s - 1
        end = index(substr(low, s + 1), "<li class=\"b_algo\"")
        end = end ? s + end : length(low) + 1
        item = substr(doc, s, end - s); ilow = tolower(item)
        h = index(ilow, "<h2"); a = h ? index(substr(ilow, h), "<a ") : 0
        if (a > 0) {
            a = h + a - 1
            tagend = index(substr(item, a), ">"); tag = substr(item, a, tagend)
            e = index(substr(ilow, a + tagend), "</a>")
            title = substr(item, a + tagend, e - 1)
            url = entities(attr(tag, "href"))
            u = param(url, "u")
            if (u ~ /^a1/) { u = b64url(substr(u, 3)); if (u ~ /^https?:\/\//) url = u }
            snip = ""
            cap = index(ilow, "class=\"b_caption")
            if (cap > 0) {
                snip = substr(item, cap)
                e = index(tolower(snip), "</p>"); if (e > 0) snip = substr(snip, 1, e - 1)
                sub(/^[^>]*>/, "", snip)
            }
            row(title, url, snip)
        }
        at = end
    }
}
