---
name: web
description: "Search the web and read web pages with curl: web_search for results with titles, addresses and excerpts, web_fetch for the text of one page. Use when the answer needs current or online information, or the user gives a link (搜一下、上网查、看看这个网页)."
metadata:
  display_name: Web search and fetch
  display_name_zh: 联网搜索和抓网页
  summary: Search the web and read pages with the system curl
  summary_zh: 用系统自带的 curl 搜索网页、读网页
---

# Web search and fetch

Two commands, run with `sh` from this skill's folder:

```sh
sh {skill_dir}/web.sh search "<query>" [count]
sh {skill_dir}/web.sh fetch "<url>" [max_chars] [skip_chars]
```

Always quote the query and the address.

## web_search

`search` prints up to `count` results (1 to 10, default 8), each a title, the address and an excerpt:

```text
Search results from Exa for: alpine python3

1. Installation of Python in Alpine Linux
   https://www.example.com/alpine-python
   To install Python in Alpine Linux, run apk add python3 ...
```

It tries free services that need no key, one after another: Exa, Parallel, Firecrawl, AnySearch, You.com, DuckDuckGo, Bing. The first line says which one answered. Search in the language of the content you want; the excerpts are often enough to answer, and `fetch` reads a result in full.

## web_fetch

`fetch` prints the page as plain text: `URL:`, `Title:`, how it was fetched, a blank line, then the text (scripts, styles, menus and footers removed). At most `max_chars` characters (default 8000, up to 100000); when the page is longer the last line says so and gives the `skip_chars` to read on.

- When the site blocks the request, shows a human check, needs JavaScript, or uses an encoding this phone cannot convert (GBK pages on Android), it asks Exa, Firecrawl or Parallel to fetch the page and says which one did.
- Images, PDFs and other files are not read: it prints the type and size. Download them with `curl -L -o <file> "<url>"` and read the file instead.
- Only `http://` and `https://` addresses. Addresses of this phone or a private network are refused; use `curl` directly for those.

## When it fails

- Exit status 1: every service failed. The output lists each one and why (`rate limited`, a timeout, no results). Try again later, rephrase the query, or tell the user the web cannot be reached now.
- Exit status 3: `curl` is not on this system. Tell the user; web search cannot run until curl is available.
- The query and the pages read are sent to these services. Do not search for passwords, keys or other secrets.
