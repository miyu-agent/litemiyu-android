#!/bin/sh
# web.sh: search the web and read web pages with the system's curl. POSIX sh (Android's mksh,
# Alpine's ash, dash, bash). Needs curl, awk, sed, grep, tr, head, mktemp; no jq.
#
#   sh web.sh search <query> [count]               up to 10 results (default 8): title, address, excerpt
#   sh web.sh fetch <url> [max_chars] [skip_chars] the page as plain text (default 8000 characters)
#
# Search tries free services that need no key, in this order: Exa, Parallel, Firecrawl,
# AnySearch, You.com, DuckDuckGo, Bing (the order of Miyu's automatic mode). Fetch reads the page
# itself first; when the site blocks it, answers a challenge page, or the text is too short or
# in an encoding this phone cannot convert, it asks Exa, Firecrawl, then Parallel to fetch it.
# No keys are used or stored. Exit status: 0 done, 1 every source failed, 2 bad arguments,
# 3 curl is missing. WEB_SOURCES (for example "DuckDuckGo Bing") limits search to those services,
# in that order.

LC_ALL=C
export LC_ALL
here=$(cd "$(dirname "$0")" && pwd)
UA='Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36'
MAX_BYTES=5000000
PROXY_MIN=200

say() { printf '%s\n' "$*"; }
fail() { printf 'web.sh: %s\n' "$*" >&2; exit 2; }

# Stock Android images ship no curl (some vendors add one), and Android 10 has no awk. When either
# is missing in Android's own sh, run this whole script inside the Linux environment if the app says
# how (LITEMIYU_LINUX_RUN: a script run with sh that runs a command there, with the app's folders
# bound at the same paths). Commands that already run inside the Linux environment get
# LITEMIYU_LINUX=<distribution id> from the core and no LITEMIYU_LINUX_RUN: there a missing program
# can only be installed with the package manager.
if ! command -v curl >/dev/null 2>&1 || ! command -v awk >/dev/null 2>&1; then
    missing=$(for c in curl awk; do command -v $c >/dev/null 2>&1 || printf '%s ' $c; done)
    if [ -z "${WEB_IN_LINUX:-}" ] && [ -z "${LITEMIYU_LINUX:-}" ] && [ -n "${LITEMIYU_LINUX_RUN:-}" ] && [ -f "$LITEMIYU_LINUX_RUN" ]; then
        WEB_IN_LINUX=1 exec sh "$LITEMIYU_LINUX_RUN" env WEB_IN_LINUX=1 sh "$here/web.sh" "$@"
    fi
    if [ -n "${WEB_IN_LINUX:-}" ] || [ -n "${LITEMIYU_LINUX:-}" ]; then
        say "web.sh: this Linux distribution (${LITEMIYU_LINUX:-the Linux environment}) has no ${missing% }. Install it with the package manager first (apt-get install -y curl, or apk add curl) and try again."
    else
        say "web.sh: this phone has no ${missing% }, so web search and fetch cannot run here."
        say "Installing the Linux environment (Settings) makes them work."
    fi
    exit 3
fi

tmp=$(mktemp -d "${TMPDIR:-/tmp}/web.XXXXXX") || fail "cannot create a temporary directory"
trap 'rm -rf "$tmp"' EXIT
trap 'exit 130' INT TERM

# Text that goes into JSON: backslash, quote and control characters escaped.
json_str() {
    printf '%s' "$1" | awk 'BEGIN { RS = "\001" } {
        s = $0; gsub(/\\/, "\\\\", s); gsub(/"/, "\\\"", s); gsub(/\n/, "\\n", s)
        gsub(/\r/, "\\r", s); gsub(/\t/, "\\t", s); gsub(/[\001-\037]/, " ", s); printf "%s", s }'
}

# Values of the flattened JSON on stdin whose path matches the awk regex $1, one per line.
pick() { awk -F '\t' -v re="$1" '$1 ~ re { sub(/^[^\t]*\t/, ""); print }'; }

# Turns the \037 markers of json.awk back into newlines.
lines() { tr '\037' '\n'; }

limited_words='rate limit|rate-limit|ratelimit|too many requests|quota|credit|usage limit|limit reached|insufficient balance'

# --- MCP over HTTP (Streamable HTTP, JSON or SSE answers) -------------------------------------
# mcp_call <endpoint> <tool> <arguments-json> <timeout>: the text content of the tool's answer on
# stdout; on failure returns 1 and leaves the reason in $tmp/why.
mcp_post() { # <endpoint> <session> <json> <timeout> <body-out> <headers-out>
    if [ -n "$2" ]; then
        printf '%s' "$3" | curl -sS --proto =https --max-time "$4" -o "$5" -D "$6" -w '%{http_code}' \
            -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream' \
            -H 'MCP-Protocol-Version: 2025-06-18' -H "Mcp-Session-Id: $2" --data-binary @- --url "$1" 2>"$tmp/err"
    else
        printf '%s' "$3" | curl -sS --proto =https --max-time "$4" -o "$5" -D "$6" -w '%{http_code}' \
            -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream' \
            -H 'MCP-Protocol-Version: 2025-06-18' --data-binary @- --url "$1" 2>"$tmp/err"
    fi
}
# The JSON-RPC answer in a body that is plain JSON or SSE.
rpc_answer() {
    if grep -q '^data:' "$1"; then
        grep '^data:' "$1" | sed 's/^data: *//' | grep -E '"result"|"error"' | tail -n 1
    else
        cat "$1"
    fi
}
mcp_call() {
    url=$1; tool=$2; args=$3; secs=$4
    hello='{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"litemiyu-web","version":"1"}}}'
    code=$(mcp_post "$url" "" "$hello" "$secs" "$tmp/b" "$tmp/h") || { why_curl; return 1; }
    case $code in 2??) ;; 429|402) say "rate limited (HTTP $code)" > "$tmp/why"; return 1 ;;
        *) say "HTTP $code: $(head -c 160 "$tmp/b" | tr '\n' ' ')" > "$tmp/why"; return 1 ;; esac
    sid=$(grep -i '^mcp-session-id:' "$tmp/h" | tail -n 1 | sed 's/^[^:]*: *//' | tr -d '\r\n')
    case $sid in *[!A-Za-z0-9._:-]*) sid= ;; esac
    mcp_post "$url" "$sid" '{"jsonrpc":"2.0","method":"notifications/initialized"}' "$secs" "$tmp/n" "$tmp/nh" >/dev/null
    call='{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"'"$tool"'","arguments":'"$args"'}}'
    code=$(mcp_post "$url" "$sid" "$call" "$secs" "$tmp/b" "$tmp/h") || { why_curl; return 1; }
    case $code in 2??) ;; 429|402) say "rate limited (HTTP $code)" > "$tmp/why"; return 1 ;;
        *) say "HTTP $code: $(head -c 160 "$tmp/b" | tr '\n' ' ')" > "$tmp/why"; return 1 ;; esac
    rpc_answer "$tmp/b" | awk -f "$here/json.awk" > "$tmp/flat"
    err=$(pick '^\.error\.message$' < "$tmp/flat" | head -n 1)
    text=$(pick '^\.result\.content\[[0-9]+\]\.text$' < "$tmp/flat")
    if [ -n "$err" ] || [ "$(pick '^\.result\.isError$' < "$tmp/flat")" = true ]; then
        reason=${err:-$(printf '%s' "$text" | lines | head -c 200 | tr '\n' ' ')}
        if printf '%s' "$reason" | grep -qiE "$limited_words"; then say "rate limited: $reason" > "$tmp/why"
        else say "$reason" > "$tmp/why"; fi
        return 1
    fi
    [ -n "$text" ] || { say "an empty answer" > "$tmp/why"; return 1; }
    printf '%s\n' "$text" | lines
}
why_curl() { say "$(head -n 1 "$tmp/err" | sed 's/^curl: *([0-9]*) *//')" > "$tmp/why"; }

# --- search ---------------------------------------------------------------------------------
# Each source prints "title<TAB>url<TAB>snippet" lines or returns 1 with the reason in $tmp/why.
exa_search() {
    mcp_call https://mcp.exa.ai/mcp web_search_exa "{\"query\":\"$q\",\"numResults\":$want,\"objective\":\"$q\"}" 20 > "$tmp/t" || return 1
    awk '
        function flush() { if (url != "") { gsub(/[\t\n]+/, " ", snip); print title "\t" url "\t" snip } title = url = snip = ""; body = 0 }
        /^Title: / && (getline nx) > 0 { if (nx ~ /^URL: /) { flush(); title = substr($0, 8); url = substr(nx, 6); next } $0 = $0 "\n" nx }
        /^(Highlights|Text):[ ]*$/ { body = 1; next }
        body { snip = snip " " $0 }
        END { flush() }' "$tmp/t"
}
parallel_search() {
    sid="litemiyu-$(date +%s)$$"
    mcp_call https://search.parallel.ai/mcp web_search "{\"objective\":\"$q\",\"search_queries\":[\"$q\"],\"session_id\":\"$sid\"}" 20 > "$tmp/t" || return 1
    awk -f "$here/json.awk" "$tmp/t" | awk -F '\t' '
        match($1, /^\.results\[[0-9]+\]\./) { i = substr($1, 10, RLENGTH - 11) + 0; k = substr($1, RLENGTH + 1)
            if (i > n) n = i
            if (k == "title") t[i] = $2; else if (k == "url") u[i] = $2
            else if (k ~ /^excerpts\[/) s[i] = s[i] " " $2 }
        END { for (i = 0; i <= n; i++) if (u[i] != "") { gsub(/\037/, " ", s[i]); print t[i] "\t" u[i] "\t" s[i] } }'
}
firecrawl_search() {
    mcp_call https://mcp.firecrawl.dev/v2/mcp firecrawl_search "{\"query\":\"$q\",\"limit\":$want}" 20 > "$tmp/t" || return 1
    awk -f "$here/json.awk" "$tmp/t" | awk -F '\t' '
        match($1, /^\.data(\.web)?\[[0-9]+\]\./) { p = substr($1, 1, RLENGTH); k = substr($1, RLENGTH + 1)
            if (!(p in seen)) { seen[p] = 1; order[++n] = p }
            if (k == "title") t[p] = $2; else if (k == "url") u[p] = $2; else if (k == "description") s[p] = $2 }
        END { for (i = 1; i <= n; i++) { p = order[i]; if (u[p] != "") { gsub(/\037/, " ", s[p]); print t[p] "\t" u[p] "\t" s[p] } } }'
}
anysearch_search() {
    max=$want; [ "$max" -gt 10 ] && max=10
    code=$(printf '{"query":"%s","max_results":%s}' "$q" "$max" | curl -sS --proto =https --max-time 20 -o "$tmp/b" -w '%{http_code}' \
        -H 'Content-Type: application/json' --data-binary @- --url https://api.anysearch.com/v1/search 2>"$tmp/err") || { why_curl; return 1; }
    case $code in 429|402) say "rate limited (HTTP $code)" > "$tmp/why"; return 1 ;; 5??) say "HTTP $code" > "$tmp/why"; return 1 ;; esac
    awk -f "$here/json.awk" "$tmp/b" > "$tmp/flat"
    if [ "$(pick '^\.code$' < "$tmp/flat")" != 0 ]; then
        msg=$(pick '^\.message$' < "$tmp/flat" | head -n 1)
        msg=${msg:-HTTP $code: $(head -c 160 "$tmp/b")}
        if printf '%s' "$msg" | grep -qiE "$limited_words"; then say "rate limited: $msg" > "$tmp/why"; else say "$msg" > "$tmp/why"; fi
        return 1
    fi
    awk -F '\t' '
        match($1, /^\.data\.results\[[0-9]+\]\./) { i = substr($1, 15, RLENGTH - 16) + 0; k = substr($1, RLENGTH + 1)
            if (i > n) n = i
            if (k == "title") t[i] = $2; else if (k == "url") u[i] = $2
            else if (k == "content") c[i] = $2; else if (k == "snippet") s[i] = $2 }
        END { for (i = 0; i <= n; i++) if (u[i] != "") { x = c[i] != "" ? c[i] : s[i]; gsub(/\037/, " ", x); print t[i] "\t" u[i] "\t" x } }' "$tmp/flat"
}
you_search() {
    mcp_call 'https://api.you.com/mcp?profile=free' you-search "{\"query\":\"$q\",\"count\":$want}" 20 > "$tmp/t" || return 1
    awk -f "$here/json.awk" "$tmp/t" | awk -F '\t' '
        match($1, /^\.results\.web\[[0-9]+\]\./) { i = substr($1, 14, RLENGTH - 15) + 0; k = substr($1, RLENGTH + 1)
            if (i > n) n = i
            if (k == "title") t[i] = $2; else if (k == "url") u[i] = $2
            else if (k == "description") d[i] = $2; else if (k ~ /^contents\.highlights\[/) h[i] = h[i] " " $2 }
        END { for (i = 0; i <= n; i++) if (u[i] != "") { x = h[i] != "" ? h[i] : d[i]; gsub(/\037/, " ", x); print t[i] "\t" u[i] "\t" x } }'
}
scrape_search() { # <mode> <url> <curl data args…>
    mode=$1; url=$2; shift 2
    code=$(curl -sS --proto =https --max-time 20 -G -A "$UA" -o "$tmp/b" -w '%{http_code}' "$@" --url "$url" 2>"$tmp/err") || { why_curl; return 1; }
    case $code in 2??) ;; 429|403|202) say "rate limited or blocked (HTTP $code)" > "$tmp/why"; return 1 ;; *) say "HTTP $code" > "$tmp/why"; return 1 ;; esac
    awk -v mode="$mode" -f "$here/html.awk" "$tmp/b" > "$tmp/r"
    if [ ! -s "$tmp/r" ] && grep -qiE 'anomaly\.js|challenge-form|captcha|/challenge/|unusual traffic' "$tmp/b"; then
        say "asked for a human check (captcha)" > "$tmp/why"; return 1
    fi
    cat "$tmp/r"
}
duckduckgo_search() { scrape_search ddg https://html.duckduckgo.com/html/ --data-urlencode "q=$query"; }
bing_search() {
    if printf '%s' "$query" | grep -q '[^ -~]'; then set -- mkt=zh-CN setlang=zh; else set -- mkt=en-US setlang=en; fi
    scrape_search bing https://www.bing.com/search --data-urlencode "q=$query" -d "$1" -d "$2"
}

# Prints the numbered results from "title<TAB>url<TAB>snippet" lines, at most $want, excerpts cut
# to about 900 bytes (whole UTF-8 characters: 300 Chinese characters or about 900 letters).
show_results() {
    awk -F '\t' -v want="$want" '
        function cut(s, most,    i, c, k, out) {
            if (length(s) <= most) return s
            out = substr(s, 1, most)
            while (length(out) > 0) { c = substr(out, length(out), 1); if (c >= "\200" && c < "\300") out = substr(out, 1, length(out) - 1); else break }
            if (length(out) > 0 && substr(out, length(out), 1) >= "\300") out = substr(out, 1, length(out) - 1)
            return out "..."
        }
        $2 ~ /^https?:\/\// && !seen[$2]++ && n < want {
            n++; t = $1; s = $3; gsub(/[ ]+/, " ", s); sub(/^ /, "", s)
            print n ". " (t == "" ? $2 : t); print "   " $2; if (s != "") print "   " cut(s, 900)
        }
        END { if (n == 0) exit 1 }'
}

search() {
    query=$1; want=${2:-8}
    [ -n "$query" ] || fail "usage: web.sh search <query> [count]"
    case $want in ''|*[!0-9]*) fail "count must be a number from 1 to 10" ;; esac
    [ "$want" -ge 1 ] && [ "$want" -le 10 ] || fail "count must be a number from 1 to 10"
    q=$(json_str "$query")
    reasons=""
    for src in ${WEB_SOURCES:-Exa Parallel Firecrawl AnySearch You.com DuckDuckGo Bing}; do
        case $src in
            You.com) fn=you_search ;;
            Exa|Parallel|Firecrawl|AnySearch|DuckDuckGo|Bing) fn=$(printf '%s' "$src" | tr 'A-Z' 'a-z')_search ;;
            *) fail "unknown search service in WEB_SOURCES: $src" ;;
        esac
        : > "$tmp/why"
        # A subshell each: sh has no local variables, and the helpers share names.
        if ( $fn ) > "$tmp/res" 2>/dev/null && show_results < "$tmp/res" > "$tmp/out"; then
            say "Search results from $src for: $query"
            say
            cat "$tmp/out"
            return 0
        fi
        why=$(head -n 1 "$tmp/why"); [ -n "$why" ] || why="no results"
        reasons="$reasons
- $src: $why"
    done
    say "web.sh: every search service failed for: $query$reasons"
    return 1
}

# --- fetch ----------------------------------------------------------------------------------
# Accepts only http and https addresses without spaces, quotes, backslashes or control characters,
# without user names, and not pointing at this phone or a private network by a literal address.
check_url() {
    u=$1
    case $u in http://*|https://*) ;; *) fail "only http:// and https:// addresses can be fetched" ;; esac
    if printf '%s' "$u" | LC_ALL=C grep -q "[[:space:][:cntrl:]\"'\\\\<>\`]"; then
        fail "the address has spaces, quotes or control characters; percent-encode them"
    fi
    [ ${#u} -le 8192 ] || fail "the address is longer than 8192 characters"
    hostport=${u#*://}; hostport=${hostport%%[/?#]*}
    case $hostport in *@*) fail "addresses with a user name or password are not fetched" ;; esac
    host=$(printf '%s' "$hostport" | sed 's/^\[\(.*\)\].*$/\1/; t; s/:[0-9]*$//' | tr 'A-Z' 'a-z')
    case $host in
        ''|localhost|*.localhost|*.local|0.*|127.*|10.*|192.168.*|169.254.*|172.1[6-9].*|172.2[0-9].*|172.3[01].*|100.6[4-9].*|100.[7-9][0-9].*|100.1[01][0-9].*|100.12[0-7].*|::|::1|fc*:*|fd*:*|fe80:*|::ffff:*)
            fail "$host is this phone or a private network address; use curl directly for local services" ;;
    esac
    case $host in *[!0-9.]*) ;; *) case $host in *.*.*.*) ;; *) fail "write the address as a host name or a dotted IPv4 address" ;; esac ;; esac
}

proxy_fetch() { # <url>: tries Exa, Firecrawl, Parallel; prints "SOURCE<TAB>name", "TITLE<TAB>title", then text
    u=$(json_str "$1"); preasons=""
    for src in Exa Firecrawl Parallel; do
        : > "$tmp/why"
        case $src in
            Exa) ok=0; mcp_call https://mcp.exa.ai/mcp web_fetch_exa "{\"urls\":[\"$u\"],\"maxCharacters\":200000}" 45 > "$tmp/p" && ok=1
                if [ $ok = 1 ]; then
                    title=$(head -n 1 "$tmp/p" | sed -n 's/^# //p')
                    [ -n "$title" ] && sed -i '1d' "$tmp/p"
                    awk 'skip && /^[A-Za-z]{1,12}: / { next } { skip = 0; print }' skip=1 "$tmp/p" > "$tmp/pt"
                fi ;;
            Firecrawl) ok=0; mcp_call https://mcp.firecrawl.dev/v2/mcp firecrawl_scrape "{\"url\":\"$u\",\"formats\":[\"markdown\"],\"onlyMainContent\":true}" 45 > "$tmp/p" && ok=1
                if [ $ok = 1 ]; then
                    awk -f "$here/json.awk" "$tmp/p" > "$tmp/flat"
                    title=$(pick '^\.metadata\.title$' < "$tmp/flat" | head -n 1)
                    pick '^\.markdown$' < "$tmp/flat" | lines > "$tmp/pt"
                fi ;;
            Parallel) ok=0; mcp_call https://search.parallel.ai/mcp web_fetch "{\"urls\":[\"$u\"],\"full_content\":true,\"session_id\":\"litemiyu-$(date +%s)$$\"}" 45 > "$tmp/p" && ok=1
                if [ $ok = 1 ]; then
                    awk -f "$here/json.awk" "$tmp/p" > "$tmp/flat"
                    title=$(pick '^\.results\[0\]\.title$' < "$tmp/flat" | head -n 1)
                    pick '^\.results\[0\]\.full_content$' < "$tmp/flat" | lines > "$tmp/pt"
                    [ -s "$tmp/pt" ] || pick '^\.results\[0\]\.excerpts\[[0-9]+\]$' < "$tmp/flat" | lines > "$tmp/pt"
                fi ;;
        esac
        if [ $ok = 1 ]; then
            chars=$(tr -d ' \n\t' < "$tmp/pt" | awk '{ n += gsub(/[^\200-\277]/, "") } END { print n + 0 }')
            if [ "$chars" -ge $PROXY_MIN ]; then
                printf 'SOURCE\t%s\nTITLE\t%s\n' "$src" "$title"; cat "$tmp/pt"; return 0
            fi
            say "only $chars characters came back" > "$tmp/why"
        fi
        preasons="$preasons; $src: $(head -n 1 "$tmp/why")"
    done
    say "${preasons#; }" > "$tmp/proxywhy"
    return 1
}

# Prints the text on stdin from character $2 on, at most $1 characters, and a note when cut.
clip() {
    awk -v most="$1" -v skip="$2" 'BEGIN { RS = "\001" } { doc = doc (NR > 1 ? RS : "") $0 }
        END {
            n = length(doc); chars = 0; start = 0; stop = n
            for (i = 1; i <= n; i++) {
                c = substr(doc, i, 1)
                if (c >= "\200" && c < "\300") continue
                if (chars == skip && !start) start = i
                if (chars == skip + most) { stop = i - 1; break }
                chars++
            }
            if (!start) { print "[nothing left after skipping " skip " characters]"; exit }
            total = chars
            for (j = stop + 1; j <= n; j++) { c = substr(doc, j, 1); if (c < "\200" || c >= "\300") total++ }
            printf "%s", substr(doc, start, stop - start + 1)
            if (stop < n) printf "\n\n[cut: showed characters %d to %d of about %d; run again with skip_chars %d to read on]\n", skip + 1, skip + most, total, skip + most
        }'
}

fetch() {
    url=$1; most=${2:-8000}; skip=${3:-0}
    [ -n "$url" ] || fail "usage: web.sh fetch <url> [max_chars] [skip_chars]"
    case $most$skip in *[!0-9]*) fail "max_chars and skip_chars must be numbers" ;; esac
    [ "$most" -ge 100 ] && [ "$most" -le 100000 ] || fail "max_chars must be from 100 to 100000"
    check_url "$url"
    { curl -sS -L --max-redirs 5 --proto =http,https --proto-redir =http,https --connect-timeout 10 --max-time 20 \
        --compressed -A "$UA" -H 'Accept: text/html,application/xhtml+xml,text/plain;q=0.9,*/*;q=0.8' \
        -D "$tmp/h" -o - --url "$url" 2>"$tmp/err"; echo $? > "$tmp/rc"; } | head -c $MAX_BYTES > "$tmp/b"
    # The last response's headers (after redirects).
    awk '/^HTTP\// { n++ } { h[n] = h[n] $0 "\n" } END { printf "%s", h[n] }' "$tmp/h" 2>/dev/null | tr -d '\r' > "$tmp/last"
    status=$(head -n 1 "$tmp/last" | awk '{ print $2 }')
    ctype=$(grep -i '^content-type:' "$tmp/last" | tail -n 1 | sed 's/^[^:]*: *//' | tr 'A-Z' 'a-z')
    size=$(wc -c < "$tmp/b" | tr -d ' ')
    rc=$(cat "$tmp/rc")
    reason=""
    case $rc in
        0|23) ;;
        *) reason=$(head -n 1 "$tmp/err" | sed 's/^curl: *([0-9]*) *//') ;;
    esac
    [ "$rc" = 23 ] || [ "$size" -lt $MAX_BYTES ] || reason=""
    cut_note=""; [ "$size" -ge $MAX_BYTES ] && cut_note=" (only the first $MAX_BYTES bytes were read)"
    if [ -z "$reason" ]; then
        case $status in
            2??) ;;
            401|403|429|451|503) reason="the site answered HTTP $status" ;;
            *) say "web.sh: $url answered HTTP $status"; head -c 300 "$tmp/b" | tr -d '\000'; say; return 1 ;;
        esac
    fi
    kind=
    if [ -z "$reason" ]; then
        case $ctype in
            text/html*|application/xhtml*) kind=html ;;
            text/*|application/json*|application/xml*|application/*+xml*|application/*+json*|application/javascript*|application/x-yaml*|application/yaml*|application/toml*|"") kind=text ;;
            *) say "web.sh: $url is ${ctype%%;*}, $size bytes$cut_note: not read as text."
               say "Download it with curl -o and open it as a file instead."; return 0 ;;
        esac
        if [ -z "$ctype" ]; then
            if head -c 2000 "$tmp/b" | grep -qiE '<html|<!doctype html'; then kind=html
            elif LC_ALL=C grep -q '[[:cntrl:]]' "$tmp/b" && tr -d '\t\n\r' < "$tmp/b" | LC_ALL=C grep -q '[\001-\010\016-\037]'; then
                say "web.sh: $url has no content type and is not text ($size bytes)."; return 0
            fi
        fi
        charset=$(printf '%s' "$ctype" | sed -n 's/.*charset=["]*\([A-Za-z0-9_-]*\).*/\1/p')
        if [ -z "$charset" ] && [ "$kind" = html ]; then
            charset=$(head -c 4000 "$tmp/b" | tr 'A-Z' 'a-z' | sed -n 's/.*<meta[^>]*charset=["'"'"']*\([a-z0-9_-]*\).*/\1/p' | head -n 1)
        fi
        case $charset in
            ''|utf-8|utf8|us-ascii|ascii) ;;
            *) if command -v iconv >/dev/null 2>&1 && iconv -f "$charset" -t UTF-8 < "$tmp/b" > "$tmp/u" 2>/dev/null; then
                   mv "$tmp/u" "$tmp/b"
               else
                   reason="the page is in $charset, which this system cannot convert"
               fi ;;
        esac
    fi
    if [ -z "$reason" ]; then
        if [ "$kind" = html ]; then
            awk -v mode=text -f "$here/html.awk" "$tmp/b" > "$tmp/x"
            title=$(head -n 1 "$tmp/x" | sed 's/^TITLE\t*//')
            sed '1d' "$tmp/x" > "$tmp/text"
        else
            title=""; tr -d '\000\r' < "$tmp/b" > "$tmp/text"
        fi
        chars=$(tr -d ' \n\t' < "$tmp/text" | awk '{ n += gsub(/[^\200-\277]/, "") } END { print n + 0 }')
        if grep -qiE 'cf-challenge|challenge-platform|captcha|unusual traffic|enable javascript and cookies' "$tmp/b" && [ "$chars" -lt 2000 ]; then
            reason="the site answered a human check (captcha) page"
        elif [ "$chars" -lt $PROXY_MIN ]; then
            reason="only $chars characters of text (a login page, or the page needs JavaScript)"
        fi
    fi
    if [ -z "$reason" ]; then
        say "URL: $url"
        [ -n "$title" ] && say "Title: $title"
        say "Fetched directly$cut_note."
        say
        clip "$most" "$skip" < "$tmp/text"
        return 0
    fi
    if ( proxy_fetch "$url" ) > "$tmp/pp"; then
        src=$(sed -n '1s/^SOURCE\t//p' "$tmp/pp"); title=$(sed -n '2s/^TITLE\t//p' "$tmp/pp")
        say "URL: $url"
        [ -n "$title" ] && say "Title: $title"
        say "Fetched by $src (reading it directly failed: $reason)."
        say
        sed '1,2d' "$tmp/pp" | clip "$most" "$skip"
        return 0
    fi
    say "web.sh: could not read $url: $reason. The fetch services failed too: $(cat "$tmp/proxywhy")"
    return 1
}

case ${1:-} in
    search) shift; search "${1:-}" "${2:-}" ;;
    fetch) shift; fetch "${1:-}" "${2:-}" "${3:-}" ;;
    *) fail "usage: web.sh search <query> [count] | web.sh fetch <url> [max_chars] [skip_chars]" ;;
esac
