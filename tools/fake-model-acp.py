#!/usr/bin/env python3
"""对着真核心测 ACP 客户端时用的假模型：OpenAI Chat 兼容的流式接口，只听 127.0.0.1，设备经 adb reverse 访问。
不需要也不检查任何密钥。照用户最后一句话（最后一条用户消息的最后一行）里的记号走剧本：

    REAL-TOOL  先出一段思考，调 shell 跑 printf，拿到结果后说一句话结束。
    REAL-ASK   调 ask_user 问一道单选题，拿到回答后把回答原样说出来。
    REAL-SLOW  慢慢出字（每 0.5 秒一段，共 60 段），给「取消一轮」用。
    别的       说一句话结束；压缩的摘要请求回一段带 <summary> 的摘要。

每个请求的模型名和最后一条消息追加进日志（一行一个 JSON）。

    fake-model-acp.py <端口> <请求日志>
"""
import http.server
import json
import sys
import time

PORT, LOG = int(sys.argv[1]), sys.argv[2]
COMMAND = "printf '你好🙂\\n第二行✅\\n'"
QUESTIONS = {"questions": [{"question": "选哪个颜色？🎨", "header": "颜色",
                            "options": [{"label": "红"}, {"label": "绿"}]}]}


def usage():
    return {"prompt_tokens": 1200, "completion_tokens": 30, "total_tokens": 1230}


def delta(d, finish=None, with_usage=False):
    e = {"choices": [{"index": 0, "delta": d, "finish_reason": finish}]}
    if with_usage:
        e["usage"] = usage()
    return e


def call(n, name, args):
    c = {"index": 0, "id": f"call_real_{n}", "type": "function",
         "function": {"name": name, "arguments": json.dumps(args, ensure_ascii=False)}}
    return [delta({"role": "assistant", "tool_calls": [c]}), delta({}, "tool_calls", True)]


def text(words, thought=None):
    out = []
    if thought:
        out.append(delta({"role": "assistant", "reasoning_content": thought}))
    out.append(delta({"role": "assistant", "content": words}))
    out.append(delta({}, "stop", True))
    return out


def said(msg):
    content = msg.get("content")
    return json.dumps(content, ensure_ascii=False) if not isinstance(content, str) else content


def script(req):
    msgs = req.get("messages") or []
    last = msgs[-1] if msgs else {}
    if last.get("role") == "user":
        words = said(last)
        # 核心在用户的话前面拼了环境说明，话本身在最后一行；压缩的摘要请求最后一行是要求，不会撞上记号。
        lines = words.rstrip().splitlines() or [""]
        words = lines[-1]
        if "<summary>" in said(last):
            return text("<analysis>只有几句测试的话。</analysis>\n<summary>跑过命令，颜色选了绿🙂</summary>")
        if "REAL-TOOL" in words:
            return [delta({"role": "assistant", "reasoning_content": "先跑一下命令🤔"})] + call(1, "shell", {
                "command": COMMAND, "description": "打印两行"})
        if "REAL-ASK" in words:
            return call(2, "ask_user", QUESTIONS)
        if "REAL-SLOW" in words:
            return "slow"
    if last.get("role") == "tool":
        prev = msgs[-2] if len(msgs) >= 2 else {}
        name = ((prev.get("tool_calls") or [{}])[0].get("function") or {}).get("name")
        if name == "shell":
            return text("工具跑完了✅", "看到输出了")
        if name == "ask_user":
            return text("你的回答是：" + said(last))
    return text("好的，这是摘要🙂")


class H(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_POST(self):  # noqa: N802
        n = int(self.headers.get("Content-Length") or 0)
        try:
            req = json.loads(self.rfile.read(n))
        except ValueError:
            req = {}
        msgs = req.get("messages") or [{}]
        with open(LOG, "a") as out:
            out.write(json.dumps({"model": req.get("model"), "last": msgs[-1]}, ensure_ascii=False) + "\n")
        events = script(req)
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        if events == "slow":
            self.send_header("Connection", "close")
            self.end_headers()
            try:
                for i in range(60):
                    chunk = delta({"role": "assistant", "content": f"第{i}段……"})
                    self.wfile.write(f"data: {json.dumps(chunk, ensure_ascii=False)}\n\n".encode())
                    self.wfile.flush()
                    time.sleep(0.5)
                end = delta({}, "stop", True)
                self.wfile.write(f"data: {json.dumps(end)}\n\ndata: [DONE]\n\n".encode())
            except (BrokenPipeError, ConnectionResetError):
                pass
            self.close_connection = True
            return
        body = "".join(f"data: {json.dumps(e, ensure_ascii=False)}\n\n" for e in events) + "data: [DONE]\n\n"
        body = body.encode()
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):  # noqa: N802
        self.send_response(404)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def log_message(self, *_a):
        pass


http.server.ThreadingHTTPServer(("127.0.0.1", PORT), H).serve_forever()
