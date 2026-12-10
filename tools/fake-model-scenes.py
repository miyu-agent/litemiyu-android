#!/usr/bin/env python3
"""界面实测、量流式性能用的假模型：OpenAI Chat 兼容的流式接口，只听 127.0.0.1，设备经 adb reverse 访问。
不需要也不检查任何密钥。照这一轮里用户那句话（最后一条用户消息的最后一行）里的记号演一个场面，在界面上打一个词就能触发：

    SCENE-LONG    流式地出一篇约 200 行的 Markdown（标题、列表、粗体、行内代码、代码块、表格、引用、链接、分隔线，中英文和表情）
    SCENE-THINK   先流式地思考，再回答
    SCENE-TOOLS   一轮里四个工具：命令（输出 300 行）、写文件、改文件（有差异）、读文件，最后说一句
    SCENE-DANGER  造旧日志用的一步（帮手一百三十三）：一条无害的命令（列出家目录，什么都不删）。主线 HZ-3 起核心不再拦任何命令，
                  要看旧会话里「未执行」那一步的样子：先演这一场，再把会话日志里这一步改成以前被拦下的样子（失败、输出
                  「Not run: this command would …」、命令写回 rm -rf ~），重开会话看重放（做法见帮手一百三十三的笔记）
    SCENE-FAIL    一条退出码非零的命令
    SCENE-500     供应商回 HTTP 500（每次都回，这一轮出错）
    SCENE-429     供应商回 HTTP 429（每次都回，这一轮出错）
    SCENE-ASK     ask_user 问三道题：单选、多选、没有选项（自己写）
    SCENE-SLOW    很慢的一轮（每 0.5 秒一段，共 120 段），用来测停止键
    SCENE-FILES   在工作目录里用命令（ls、cat、echo > 文件）和文件工具（写、改、读）各走一遍，文件名带中文和表情
    SCENE-MANYFILES  用文件工具连着写 30 个文件（很深的目录、中文和表情、很长的文件名），最后改其中一个；看侧边栏「文件修改」列很多个
    SCENE-LONGRUN-<分钟>  持续这么多分钟的一轮：每一步先慢慢出几行字（约 10 秒），再跑一条约 20 秒的命令，直到时间到
    SCENE-ASKLATE 先慢慢出约 8 秒的字，再 ask_user 问 SCENE-ASK 那三道题（给人时间切到后台）
    SCENE-ASK1    照真模型的样子：先想一下、读一下工作目录，再 ask_user 问一道单选（带推荐、每项有说明），答了以后接着跑一条命令、再总结
    SCENE-ASKMULTI  一道多选（每项有说明）
    SCENE-ASKTEXT 一道没有选项的题（只能自己写）
    SCENE-ASKBIG  一道选项很多（9 项）、问题和说明都很长、有两项带文字画的单选
    SCENE-ASK3    三道题一起问：单选（带推荐）、多选、没有选项，题头都写了
    SCENE-ASKNH   四道题一起问，都没有写题头（header）：一道很长的单选（带推荐），后面是 SCENE-ASK 的三道；看「确认」页和答完以后的记录没有短名时画什么（帮手一百一十五）
    SCENE-BURN    一条占满一个 CPU 两分钟的命令（核心起的孙进程，查后台的幻影进程限制）
    SCENE-IMAGES  复述这一句收到了什么：几张图（类型、字节数、宽高）、看不了图时核心换成的占位那一句、内嵌的文件和给的路径
    SCENE-PICS    图片的一轮：命令在工作目录里生成一张 PNG 图表（绝对路径）、读工具读它（核心不发图，只给路径）、
                  回答里引用这张本机的图（相对路径）、一张网上的 https 图、一张 http 图
    SCENE-REAL    照真模型的一轮（2026-12-03 真机上 deepseek 的样子）：先说一句，再连着读工作目录（绝对路径）、跑命令、
                  思考、写 notes.md（绝对路径）、再跑命令，最后一段带编号列表、行内代码、代码块的总结；每步之间停一会儿
    SCENE-TL      时间线的大场面（一轮十几步）：很长的思考（带 Markdown）、读工作目录、有短标题和没有的命令、一条很长的
                  多行命令、失败的命令、写入、编辑、生成一张图再读它、看一眼家目录的缓存、又一段思考，最后的回答带几种链接
    SCENE-CMD1    只有一条命令（有短标题）的一轮
    SCENE-WEB     用自带的技能 web：从系统提示里技能的列表找到 web 的 SKILL.md、读它、跑一次 web.sh search，最后复述输出的头一行
    SCENE-CODE    没写语言的代码块：一行的日期、第一行很长的一段（看复制键浮在右上角）
    SCENE-HL      十几种语言的代码块各一块（代码着色，帮手一百零六）：转义的引号、跨行的注释和三引号、中文和表情、很长的一行，
                  另有没写语言的、写了不认识的语言的各一块
    SCENE-HLSLOW  同 SCENE-HL，慢慢出（约 30 秒），截流到一半的样子
    SCENE-HL1K    一块一千行的 Python 代码块，流式地出（约 30 秒）：量着色的流式开销、出完时的内存
    SCENE-HLFILES 时间线里的代码：写一个 .py、写一个 .rs 再改它（差异）、读那个 .py、跑一条带参数和变量的命令，最后说一句
    SCENE-HOLDQ / SCENE-HOLDCMD / SCENE-HOLDTHINK  量在跑时开销用：说一句后 40 秒不出字；跑一条 sleep 25 的命令；慢慢想约 45 秒
    SCENE-ROLLTHINK  慢慢想约 40 秒，每一行的字都不一样（带行号），录屏看在想的窗口滚得匀不匀用
    SCENE-GLYPH-<类>  照真模型的节奏想约 40 秒（每秒约 100 个字），平常的字里隔一小段夹一串要换字体才画得出的字（类：MATH「λ⁴ ∝ ≥ ∑」、
                  CIRCLE「① ② ③」、EMOJI「🙂🚀」、FULL「ａｂｃ１２」、CJK「中文」、SUP「x² m³ ⁿ」、ARROW「→ ⇒ ✓」、TALL 缅文和藏文（回退字体的上下伸量比汉字还大）、ALL 轮着来）：量一行里换了字那一行动不动
    SCENE-TYPO-<语言>  一篇带标题、段落、列表、代码块、表格、引用的回答（语言：EN、ZH、MIX、JA、VI、FR；TZH、TEN 是「正文 + 两列六行的表格 + 正文」），看正文的排版用
    SCENE-TOKTHINK   照真模型的节奏想约 50 秒（每 10 毫秒来一小段、每段 2 个字，约每秒 200 个字，同真机上 deepseek 的思考），再说一句：量在想时的开销用
    SCENE-ROLL50  量在想的窗口闪不闪、点开上面一段抽不抽（帮手五十六）：先想一下、读工作目录、跑一条命令，说一句（上面那一段收起），
                  再跑一条命令、接着想约 20 秒（每 50 毫秒来一段，行长短不一），再跑一条命令，最后说一句
    SCENE-ROLL50L 同 SCENE-ROLL50，但第一段是三十条很快的命令（点开一段很长的时间线）
    SCENE-MIDOPEN 一轮在跑时点开前面一段、再点开一步的详情往下滚（帮手一百二十二）：第一段是很长的思考（约 60 行）和一条输出 300 行的命令、
                  写一个文件、改它（差异 40 多行），说一段正文，再跑一条约 8 秒的命令（这时还跟着最新的），然后慢慢地出很长的正文（约两分钟）
    SCENE-AGENTOPEN 派一个子代理照 SCENE-MIDOPEN 做（约三分钟），这一轮就结束：切进子代理的对话里点开、往下滚（帮手一百二十二）
    SCENE-WIDECODE 约 100 秒慢慢出的长回答，几乎全是很宽的代码块（没写语言，每块 6 行、每行约 200 个字，块和块之间一行字）：
                  跟着最新的时候横着拖代码块，正文照样跟（帮手一百二十二）
    SCENE-WIDE1   出完的几块没写语言的代码块（帮手一百三十四，照真机那次）：一行 0123456789 连写 25 遍、一行 1,2,…,120、第一行刚好伸到复制键
                  底下的短的一块、40 行每行很宽的一块（竖着也滚）：横着滚到头看最后一个字是不是被复制键盖住，一下一下拖看到头以后归谁
    SCENE-WIDELIVE 一样样慢慢出（每样还在长的时候都有约 35～40 秒）：没写语言的很宽的代码块、写了 python 的很宽的长代码块（40 行，竖着也滚）、
                  很宽的表格（8 列）、很长的一行行内代码和一段公式（都折行、不横着滚）：横着拖还在长的那一块（帮手一百三十一）
    SCENE-WAKE    AI 自己定一次「一分钟以后再看」（schedule_wakeup），说一句就结束
    SCENE-PACE    放在 `/loop SCENE-PACE` 里：每一次都用 schedule_wakeup 定下一次（一分钟以后），循环一直开着
    SCENE-BG      起一条后台命令（`sleep 3; echo 完成🎉`，短标题「睡三秒😴」）就结束这一轮；3 秒后核心自己开一轮，假模型回一句
    SCENE-BGSLOW  同 SCENE-BG，叫醒的那一轮回得慢（约 15 秒），截得到它在跑的样子（运行状态行、停止键）
    SCENE-JOBS    起一条 30 秒、先出几行字的后台命令（短标题「睡三十秒😴」）就结束这一轮（看状态行的入口、面板、停一个）
    SCENE-JOBS2   同时起两条后台命令：一条睡 30 秒，一条很快以退出码 3 出错，就结束这一轮
    SCENE-JOBAGENT  派一个子代理（「查测试🧪」）：它先慢慢说约 8 秒，再跑一条 sleep 8 的命令，最后交回报告，约 20 秒
    SCENE-AGENTS2 同时派两个子代理（帮手七十三）：「查甲🅰️」很快做完（约 4 秒）；名字很长的那个慢（想、跑两条命令、慢慢说，约 30 秒）
    SCENE-AGENTSG 两个慢的子代理，名字开头一样（Abc测试），一个后面带回退字体的字（帮手九十一量状态行）
    SCENE-SIDEG   右侧边栏的一行字（帮手九十五）：写两个文件、起两条后台命令、派两个子代理，名字开头都一样（Abc），一个只有拉丁字母、一个
                  后面带要换字体的字（λ⁴ ∝ 🙂 ａｂ မြန်；两个都不带汉字：中文界面里汉字本来就要换字体，带了就量不出差别）；命令、子代理都慢（约 90 秒），量两行的上下沿
    SCENE-AGENTS7 同时派七个子代理（看状态行「还有 N 个」）：各自慢慢说约 25 秒
    SCENE-AGENTS3 派三个子代理（约 6、12、18 秒做完），这一轮还在跑、40 秒不出字（状态行的行数单独变）
    SCENE-AGENTS3E 同样派三个，派完这一轮就结束（之后一个一个做完、各自叫醒一轮）
    SCENE-TREE    子代理再派（帮手一百零一，核心 jobs = 2 的树）：派「团建队长🧭」，它再派两个（「调研场地🏞️」「订餐🍱」），调研场地又派一个
                  （「查交通🚌」）并起一条后台命令（「孙的后台🌰」），各自慢慢说约 60～90 秒；SCENE-TREEL 同样，名字很长（带很长的绝对路径）
    SCENE-DEEP    一层层派到第五层（连主会话）：每一层派下一层，第 4 层子代理（核心 DP-1：它没有 subagent 工具）只慢慢说约 90 秒
    SCENE-SEND-<会话编号的开头>  给那个会话发一句话（send_message；对方闲着的会自己开一轮），发完说一句
    SCENE-WATCH-<会话编号的开头> 订「对方空了告诉我」（send_message 的 notify_when_idle）
    SCENE-JOBCHATTY  起一条不停出输出的后台命令（每 0.5 秒一行、约 60 秒，每行带很长的路径）
    SCENE-STOPALL 一轮里先派一个子代理（约 150 秒）、再起一条 180 秒的后台命令，然后慢慢出字约 120 秒（帮手七十六，量「全部停止」）
    SCENE-JOBLONG 起一条很长的多行后台命令（第一行就很长，约 40 秒），看面板、状态行放不下时怎么办
    SCENE-CTX     一条命令再回答，两次请求报的输入 token 不一样（3000、5200，第二次缓存命中 5120、用量单独一条）：看「上下文」取的是哪一次
    SCENE-OVER    说一句，报的用量是 15 万 token 的输入（超过 128k 的窗口），看「上下文超出窗口」和「压缩」
    SCENE-RETRY   同一句话头两次请求回 HTTP 429（Retry-After: 1），第三次照常答（看运行状态行上的重试）
    SCENE-WAIT    先 30 秒什么都不出，再说一句（测刚发出去就打断：还没有任何输出）
    SCENE-TOOLONG 同一句话头一次请求回 HTTP 400「上下文太长」（context_length_exceeded），核心自动压缩、再发，第二次照常答
    SCENE-PREP    慢慢写一个大文件：write 的参数在约 4 秒里一段段到（看时间线上「准备写入」那一行），写完说一句
    SCENE-AGENTWAIT 派一个子代理，它头一次请求 30 秒不出字（SCENE-WAIT）；派完再给它留一句言：右侧边栏那一行写「在等模型回答」「1 条消息还没读到」
    SCENE-FORK    派一个 fork 出来的子代理（带着这边的上下文，慢慢说约 60 秒）就结束：看子代理那一行打头的分叉记号「⑂」（帮手一百四十四）
    SCENE-AGENTPULSE 派一个子代理（SCENE-SUBPULSE），派完给它留一句言；它的几次请求有长有短（8 秒、2 秒、9 秒、2 秒才开口）、中间跑短命令：
                  右侧边栏那一行「在等模型回答」时有时无（帮手一百四十一量那一行伸不伸缩）
    SCENE-PREPCUT 先报一次 write 的调用、参数到一半，接着出一段回答，最后照「截掉了」（finish_reason length）结束：核心把准备了的那一步收掉
                  （discarded），这时那一段回答还在长（帮手一百三十七随机测试撞到的先后，帮手一百三十九造）
    别的          说一句话结束；起标题的请求回一个短标题；压缩上下文要的摘要慢慢回（约 6 秒，看「正在压缩」那一行）

GET <base_url>/models 回三个模型 m1、m2、opencode-go/deepseek-v4.1-flash（设置页加供应商、刷新模型、测试连接时核心会来取）；给了第三个参数 <个数> 时，
在 m1、m2 后面再给这么多个名字像真供应商的模型（测模型列表的搜索）。

每个请求的模型名和最后一条消息追加进日志（一行一个 JSON）。

    fake-model-scenes.py <端口> <请求日志> [模型个数]
"""
import http.server
import os
import json
import re
import sys
import time

PORT, LOG = int(sys.argv[1]), sys.argv[2]
EXTRA_MODELS = int(sys.argv[3]) if len(sys.argv) > 3 else 0


def model_ids():
    """m1、m2、opencode-go/deepseek-v4.1-flash，再加 EXTRA_MODELS 个名字像真供应商的（几个家族、几个尺寸、几个版本轮着组合）。"""
    # 第三个是 fake-config.sh -l 配的长名字的模型：刷新模型列表（providers/refresh）以后它还在列表里，同真的供应商。
    ids = ["m1", "m2", "opencode-go/deepseek-v4.1-flash"]
    families = ["deepseek", "qwen", "glm", "kimi", "llama", "mistral", "gemma", "gpt-oss", "minimax", "hunyuan"]
    sizes = ["mini", "flash", "pro", "max", "turbo"]
    k = 0
    while len(ids) < 3 + EXTRA_MODELS:
        fam = families[k % len(families)]
        size = sizes[(k // len(families)) % len(sizes)]
        ver = 1 + k // (len(families) * len(sizes))
        ids.append(f"{fam}-v{ver}.{k % 3}-{size}")
        k += 1
    return ids


def scene_file(msgs):
    """这一轮写的文件名：第一次写的时候照时刻起一个（重复演不会撞上已有的文件），之后照这一轮里写过的那个。"""
    at = max((i for i, m in enumerate(msgs) if m.get("role") == "user"), default=-1)
    for m in msgs[at + 1:]:
        for c in m.get("tool_calls") or []:
            f = c.get("function") or {}
            if f.get("name") == "write":
                try:
                    return json.loads(f.get("arguments") or "{}").get("file_path")
                except ValueError:
                    pass
    return f"scene-demo-{int(time.time() * 1000) % 10_000_000}.txt"


# 这一次请求报的输入 token 数（SCENE-OVER 改它，[script] 每次先放回 1200）
PROMPT_TOKENS = [1200]


def usage():
    p = PROMPT_TOKENS[0]
    return {"prompt_tokens": p, "completion_tokens": 30, "total_tokens": p + 30}


def delta(d, finish=None, with_usage=False):
    e = {"choices": [{"index": 0, "delta": d, "finish_reason": finish}]}
    if with_usage:
        e["usage"] = usage()
    return e


def call(n, name, args):
    c = {"index": 0, "id": f"call_scene_{n}", "type": "function",
         "function": {"name": name, "arguments": json.dumps(args, ensure_ascii=False)}}
    return [(delta({"role": "assistant", "tool_calls": [c]}), 0.05), (delta({}, "tool_calls", True), 0)]


def calls(pairs):
    """一次回几个工具调用（模型同时起几条后台命令）。"""
    cs = [{"index": k, "id": f"call_scene_{k + 1}", "type": "function",
           "function": {"name": name, "arguments": json.dumps(args, ensure_ascii=False)}} for k, (name, args) in enumerate(pairs)]
    return [(delta({"role": "assistant", "tool_calls": cs}), 0.05), (delta({}, "tool_calls", True), 0)]


JOB_SLEEP = "echo 开始🚀; for i in 1 2 3; do echo 第${i}行🙂; done; sleep 30; echo 完成🎉"
JOB_LONG = ("cd /storage/emulated/0/LiteMiyu/projects/demo-application-with-a-very-long-name/app/src/main/kotlin && "
            "find . -name '*.kt' -newer ../../../../build.gradle.kts -exec grep -l 'TODO' {} \\; | sort | head -n 40\n"
            "for f in $(seq 1 40); do echo \"第 $f 个文件：io/github/example/feature$f/FeatureScreen$f.kt 还有 TODO📝\"; sleep 1; done")


def jobs_scene(scene, step):
    """后台命令和子代理的几个场面（帮手五十三）。参数照真模型（h52/walk 里真核心收到的样子）：run_in_background、description。"""
    if step > 0:
        return text("已经放到后台了，做完会自己报回来⏳")
    if scene == "SCENE-JOBS":
        return stream_text("我把它放到后台去跑。\n", gap=0.03) + call(
            1, "shell", {"command": JOB_SLEEP, "run_in_background": True, "description": "睡三十秒😴"})
    if scene == "SCENE-JOBS2":
        return stream_text("两条一起放到后台。\n", gap=0.03) + calls([
            ("shell", {"command": JOB_SLEEP, "run_in_background": True, "description": "睡三十秒😴"}),
            ("shell", {"command": "ls /不存在的目录📁; echo 找不到目录❌ >&2; exit 3", "run_in_background": True, "description": "很快失败的命令❌"}),
        ])
    if scene == "SCENE-JOBCHATTY":
        cmd = ('for i in $(seq 1 120); do echo "第 $i 行输出：/storage/emulated/0/LiteMiyu/projects/demo/build/intermediates/'
               'compiled_kotlin/很长很长的路径/文件$i.class 🙂"; sleep 0.5; done')
        return stream_text("这条会一直出输出，放到后台。\n", gap=0.03) + call(
            1, "shell", {"command": cmd, "run_in_background": True, "description": "不停地出输出📜"})
    if scene == "SCENE-JOBLONG":
        return stream_text("这条要跑一阵，放到后台。\n", gap=0.03) + call(
            1, "shell", {"command": JOB_LONG, "run_in_background": True,
                         "description": "在整个工程里找出比构建脚本新、还带 TODO 的 Kotlin 文件，逐个列出来🔍"})
    # SCENE-JOBAGENT：派一个子代理，交代里带 SCENE-JOBSUB（子代理那边照它演）
    return stream_text("我派一个子代理去查。\n", gap=0.03) + call(
        1, "subagent", {"description": "查测试🧪", "prompt": "查一下 src/ 里有没有测试，列出没有测试的函数。\nSCENE-JOBSUB"})


LONG_AGENT = "把工程里所有比构建脚本新、还带 TODO 的 Kotlin 文件找出来并逐个说明要改什么🔍"


def agents_scene(scene, step):
    """帮手七十三：同时派两个 / 七个子代理。参数照真模型（subagent 的 description、prompt）。
    帮手一百三十九：SCENE-AGENTWAIT 派一个、它在等模型时给它留一句言。
    帮手七十四：SCENE-AGENTS3 派三个（约 6、12、18 秒做完），派完以后这一轮还在跑、40 秒不出字（量状态行的行数单独变、正文没有新内容）；
    SCENE-AGENTS3E 同样派三个，派完这一轮就结束（之后一个一个做完、各自叫醒一轮）。"""
    if scene == "SCENE-FORK":
        if step == 0:
            return stream_text("我分一个出去带着这边的上下文慢慢看。\n", gap=0.03) + call(
                1, "subagent", {"description": "分叉出去看日志🔍", "prompt": "照描述做。\nSCENE-SUBT-60", "fork": True})
        return text("分出去了，做完会报回来⏳")
    if scene == "SCENE-AGENTPULSE":
        if step == 0:
            return stream_text("我派一个子代理去查。\n", gap=0.03) + calls([("subagent", {"description": "时快时慢的子代理🐢", "prompt": "照描述做。\nSCENE-SUBPULSE"})])
        if step == 1:
            return call(1, "send_message", {"to": "j1", "message": "顺便看一下日志📜"})
        return text("派出去了，它做完会报回来⏳")
    if scene == "SCENE-AGENTWAIT":
        if step == 0:
            return stream_text("我派一个子代理去查。\n", gap=0.03) + calls([("subagent", {"description": "慢慢想的子代理🐢", "prompt": "照描述做。\nSCENE-WAIT"})])
        if step == 1:
            return call(1, "send_message", {"to": "j1", "message": "顺便看一下日志📜"})
        return text("派出去了，它做完会报回来⏳")
    if scene == "SCENE-SIDEG":
        if step == 0:
            return calls([("write", {"file_path": "dirAbc/Abc plain.txt", "content": "第一行\n第二行\n"}),
                          ("write", {"file_path": "λ⁴dir🙂/Abc λ⁴ ∝ 🙂 ａｂ မြန်.txt", "content": "第一行\n第二行\n第三行 🙂\n"})])
        if step == 1:
            return calls([("shell", {"command": "sleep 90; echo 'Abc plain'", "run_in_background": True, "description": "Abc plain command"}),
                          ("shell", {"command": "sleep 90; echo 'λ⁴ ∝ 🙂'", "run_in_background": True, "description": "Abc λ⁴ ∝ 🙂 ａｂ မြန်"})])
        if step == 2:
            return calls([("subagent", {"description": "Abc plain agent", "prompt": "照描述做。\nSCENE-SUBT-90"}),
                          ("subagent", {"description": "Abc λ⁴ ∝ 🙂 ａｂ မြန်", "prompt": "照描述做。\nSCENE-SUBT-90"})])
        return text("文件写好了，命令和子代理都在后台跑🔁")
    if scene == "SCENE-AGENTSG":
        # 帮手九十一：两个子代理名字开头一样（Abc测试），一个后面带要换字体的字；都慢（量状态行的一行动不动）
        if step == 0:
            return calls([("subagent", {"description": "Abc测试 平常的名字", "prompt": "照描述做。\nSCENE-SUBSLOW"}),
                          ("subagent", {"description": "Abc测试 λ⁴ ∝ 🙂 ａｂ မြန်", "prompt": "照描述做。\nSCENE-SUBSLOW"})])
        return text("两个子代理都做完了。")
    if step > 0:
        if scene == "SCENE-AGENTS3":
            return [(delta({"role": "assistant"}), 40)] + text("三个子代理都做完了✅")
        return text("子代理都派出去了，做完会报回来⏳")
    if scene in ("SCENE-AGENTS3", "SCENE-AGENTS3E"):
        return stream_text("我派三个子代理分头查。\n", gap=0.03) + calls([
            ("subagent", {"description": f"查第{k}个目录📂 /storage/emulated/0/LiteMiyu/projects/demo/module{k}", "prompt": f"查第{k}个目录。\nSCENE-SUBT-{6 * k}"})
            for k in (1, 2, 3)
        ])
    if scene == "SCENE-AGENTS2":
        return stream_text("我派两个子代理分头查。\n", gap=0.03) + calls([
            ("subagent", {"description": "查甲🅰️", "prompt": "查一下甲🅰️。\nSCENE-SUBFAST"}),
            ("subagent", {"description": LONG_AGENT, "prompt": "照描述做。\nSCENE-SUBSLOW"}),
        ])
    return stream_text("我派七个子代理分头查。\n", gap=0.03) + calls([
        ("subagent", {"description": f"查第{k}个模块📦", "prompt": f"查第{k}个模块。\nSCENE-SUBMID"}) for k in range(1, 8)
    ])


def sub_scene(scene, step, words=""):
    """子代理那一边：SUBFAST 说一句就交；SUBSLOW 想、跑两条命令、慢慢说；SUBMID 慢慢说约 25 秒；SUBT-<秒> 慢慢说这么多秒。"""
    if scene == "SCENE-SUBT":
        secs = int(re.search(r"SCENE-SUBT-(\d+)", words).group(1))
        pieces = max(1, secs * 2)
        return stream_text("查" * pieces + "完了✅", piece=1, gap=0.5) + [(delta({}, "stop", True), 0)]
    if scene == "SCENE-SUBFAST":
        return stream_text("甲🅰️查完了，一切正常✅", piece=3, gap=0.3) + [(delta({}, "stop", True), 0)]
    if scene == "SCENE-SUBPULSE":
        # 每次请求先停这么多秒才开口（核心照这个算「在等模型回答」，等过 5 秒才写）
        waits = [8, 2, 9, 2, 7]
        if step < len(waits) - 1:
            return [(delta({"role": "assistant"}), waits[step])] + call(
                step + 1, "shell", {"command": f"sleep 1; echo 第{step + 1}步", "description": f"第 {step + 1} 步🔍"})
        return [(delta({"role": "assistant"}), waits[-1])] + stream_text("都查完了✅", piece=3, gap=0.2) + [(delta({}, "stop", True), 0)]
    if scene == "SCENE-SUBMID":
        return stream_text("我一点一点地看这个模块里的每个文件，逐个核对📝……" * 3, piece=2, gap=0.35) + [(delta({}, "stop", True), 0)]
    if step == 0:
        return stream_text("先想想从哪里找起🤔：构建脚本、源码目录、测试目录。", "reasoning_content", piece=3, gap=0.25) + call(
            1, "shell", {"command": "sleep 6; find /storage/emulated/0/LiteMiyu/projects/demo -name '*.kt' | head", "description": "找出所有 Kotlin 文件📂"})
    if step == 1:
        return stream_text("再看看哪些带 TODO。", piece=3, gap=0.2) + call(
            2, "shell", {"command": "sleep 6; grep -rl TODO /storage/emulated/0/LiteMiyu/projects/demo || true", "description": "找出带 TODO 的文件📝"})
    return stream_text("找到 3 个文件要改🧪\n\n1. `App.kt`：去掉旧的初始化\n2. `Feature.kt`：补上空值检查\n3. `Util.kt`：换掉过时的接口", piece=3, gap=0.2) + [(delta({}, "stop", True), 0)]


def peer_scene(words, step):
    """帮手七十三：给别的会话发话、订「空了告诉我」（会话编号的开头写在记号后面）。"""
    m = re.search(r"SCENE-(SEND|WATCH|SENDLATE)-([0-9a-f-]+)", words)
    if step > 0:
        return text("消息发出去了📨")
    to = m.group(2)
    if m.group(1) == "SENDLATE":
        # 先慢慢说约 10 秒（给人时间把应用切到后台），再发
        return stream_text("我先把接口改完，再告诉前端那个会话。" * 2, piece=2, gap=0.5) + call(
            1, "send_message", {"to": to, "message": "接口改好了🔧 新的字段名是 user_name，请照这个改前端。"})
    if m.group(1) == "SEND":
        return stream_text("我给那个会话发一句。\n", gap=0.03) + call(1, "send_message", {"to": to, "message": "接口改好了🔧 新的字段名是 user_name，请照这个改前端。"})
    return stream_text("对方空了我再接着做。\n", gap=0.03) + call(1, "send_message", {"to": to, "notify_when_idle": True})


def stopall_scene(step):
    """帮手七十六：「全部停止」要四样同时在：这一轮里先派一个子代理（慢慢说约 150 秒）、再起一条 180 秒的后台命令，然后这一轮自己
    慢慢出字约 120 秒（一轮在跑）；循环另用 /loop 开。都撑得过点开后台面板、点「全部停止」的时间。"""
    if step == 0:
        return stream_text("我派一个子代理去查，再放一条命令到后台。\n", gap=0.03) + call(
            1, "subagent", {"description": "慢慢查整个工程🐢 /storage/emulated/0/LiteMiyu/projects/demo", "prompt": "慢慢查。\nSCENE-SUBT-150"})
    if step == 1:
        return call(2, "shell", {"command": "echo 开始🚀; sleep 180; echo 完成🎉", "run_in_background": True, "description": "睡三分钟😴"})
    return stream_text("子代理和后台命令都在跑，我一边等一边慢慢核对每一个模块📝……" * 8, piece=2, gap=0.5) + [(delta({}, "stop", True), 0)]


def wake_scene(scene, step):
    """帮手七十四：定时触发（schedule_wakeup，参数照真核心 h72/walk/fin-loop 收到的样子）。
    SCENE-WAKE：AI 自己定一次「一分钟以后再看」（核心照 60 秒的下限），说一句就结束；到点交进来的那句不带记号，照平常回。
    SCENE-PACE：放在 `/loop SCENE-PACE` 里（AI 自己定节奏）：每一次都定下一次（一分钟以后），循环一直开着，直到停。"""
    if step > 0:
        return text("定好了，一分钟以后再来看⏰" if scene == "SCENE-WAKE" else "这一次看过了，一分钟以后再看一次🔁")
    if scene == "SCENE-WAKE":
        return stream_text("CI 还在跑，我一分钟以后再来看看。\n", gap=0.03) + call(
            1, "schedule_wakeup", {"delay_seconds": 60, "prompt": "看一下 /storage/emulated/0/LiteMiyu/projects/demo 的 CI 结果出来了没有，失败了就看日志🧾",
                                   "reason": "CI 大约需要一分钟⏳"})
    return stream_text("看了一眼，还没好。\n", gap=0.03) + call(
        1, "schedule_wakeup", {"delay_seconds": 60, "prompt": "接着盯着 CI🔁", "reason": "再等一分钟⏳"})


TREE_NAMES = {
    "A": ("团建队长🧭", "团建队长🧭 统筹 /storage/emulated/0/LiteMiyu/projects/demo/团建活动方案与预算的整体安排"),
    "B": ("调研场地🏞️", "调研场地🏞️ 对比 /storage/emulated/0/LiteMiyu/projects/demo/venues 下面每一个候选场地的交通和价格"),
    "C": ("订餐🍱", "订餐🍱 按 /storage/emulated/0/LiteMiyu/projects/demo/people.csv 里每个人的口味和忌口整理午餐的订单"),
    "D": ("查交通🚌", "查交通🚌 从 /storage/emulated/0/LiteMiyu/projects/demo/office.txt 的公司地址出发到每个场地的公交和地铁"),
}


def tree_scene(words, step):
    """帮手一百零一：子代理再派（孙辈），看状态行、右侧边栏的树。记号在交代的最后一行：主会话 SCENE-TREE，团建队长 SCENE-TRA，
    调研场地 SCENE-TRB（后面带 L 的是长名字那一套）。查交通、订餐照 SCENE-SUBT 慢慢说。"""
    m = re.search(r"SCENE-(TREE|TRA|TRB)(L?)", words.rstrip().splitlines()[-1])
    who, long = m.group(1), m.group(2)
    name = lambda k: TREE_NAMES[k][1 if long else 0]
    if who == "TREE":
        if step == 0:
            return stream_text("这件事分几块，我派一个子代理统筹。\n", gap=0.03) + call(
                1, "subagent", {"description": name("A"), "prompt": f"统筹团建：场地、订餐分给两个子代理去做。\nSCENE-TRA{long}"})
        return text("派出去了，做完会报回来⏳")
    if who == "TRA":
        if step == 0:
            return stream_text("我把场地和订餐分给两个子代理。\n", piece=3, gap=0.1) + calls([
                ("subagent", {"description": name("B"), "prompt": f"调研场地，交通另派一个子代理查。\nSCENE-TRB{long}"}),
                ("subagent", {"description": name("C"), "prompt": "订餐。\nSCENE-SUBT-70"}),
            ])
        return stream_text("等两个子代理的结果，我先把预算表的格子排好📊……" * 6, piece=2, gap=0.5) + [(delta({}, "stop", True), 0)]
    if step == 0:
        return stream_text("交通另派一个子代理查，我起一条命令先把场地列表抓下来。\n", piece=3, gap=0.1) + calls([
            ("subagent", {"description": name("D"), "prompt": "查交通。\nSCENE-SUBT-60"}),
            ("shell", {"command": "sleep 75; echo 孙完成🌰", "run_in_background": True, "description": "孙的后台🌰"}),
        ])
    return stream_text("我逐个场地对比交通和价格🏞️……" * 8, piece=2, gap=0.5) + [(delta({}, "stop", True), 0)]


def deep_scene(words, step):
    """帮手一百零一：一层层派到第五层（连主会话）。记号 SCENE-DEEP（主会话）、SCENE-DEEP-<k>（第 k 层子代理）。第 4 层子代理没有 subagent
    工具（核心 DP-1），只慢慢说。"""
    m = re.search(r"SCENE-DEEP(?:-(\d+))?", words.rstrip().splitlines()[-1])
    k = int(m.group(1) or 0)
    if k == 0:
        if step == 0:
            return stream_text("我派一个子代理，让它一层层往下派。\n", gap=0.03) + call(
                1, "subagent", {"description": "第1层🪆", "prompt": "往下派一层。\nSCENE-DEEP-1"})
        return text("派出去了⏳")
    if k < 4 and step == 0:
        return stream_text(f"第{k}层：再往下派一层。\n", piece=3, gap=0.1) + call(
            1, "subagent", {"description": f"第{k + 1}层🪆", "prompt": f"往下派一层。\nSCENE-DEEP-{k + 1}"})
    return stream_text(f"第{k}层在慢慢做🪆……" * (30 - 4 * k), piece=2, gap=0.5) + [(delta({}, "stop", True), 0)]


def jobsub_scene(step):
    """子代理那一边：先慢慢说约 8 秒，再跑一条 sleep 8 的命令，最后交回报告。"""
    if step == 0:
        return stream_text("我先看看 src/ 下面有哪些文件，再逐个对照测试目录🔍：main、util、parser 三个包都要看。\n", piece=2, gap=0.25) + call(
            1, "shell", {"command": "sleep 8; ls -R /storage/emulated/0/LiteMiyu/projects/demo/src", "description": "列出源码目录"})
    return stream_text("查完了：3 个函数没有测试🧪\n\n1. `parseHeader`\n2. `mergeRows`\n3. `formatTitle`", piece=4, gap=0.1) + [(delta({}, "stop", True), 0)]


def stream_text(words, field="content", piece=12, gap=0.02):
    """把一段字切成小段，每段之间停 gap 秒。"""
    out = []
    for i in range(0, len(words), piece):
        out.append((delta({"role": "assistant", field: words[i:i + piece]}), gap))
    return out


def text(words, thought=None, thought_gap=0.02):
    out = []
    if thought:
        out += stream_text(thought, "reasoning_content", gap=thought_gap)
    out += stream_text(words)
    out.append((delta({}, "stop", True), 0))
    return out


def long_markdown():
    parts = ["# 流式输出的长回答 📝\n\nThis answer mixes **中文**, English and emoji 🙂 to test the renderer.\n"]
    for n in range(1, 7):
        parts.append(f"""
## 第 {n} 节：Section {n}

这一段说明 `section_{n}` 是怎么工作的。**粗体**、*斜体*、`行内代码` 和 [一个链接](https://example.com/{n}) 都在同一行里。
A longer English sentence follows so that the line wraps on a phone screen and the layout has to break it in the middle 🚀.

### {n}.1 三级标题：步骤

#### 四级标题：细节

路径一长就要折行：`/storage/emulated/0/LiteMiyu/projects/demo-{n}/src/main/kotlin/io/github/example/App.kt`。

- 第一项：读取配置
- 第二项：处理 **{n * 10}** 个文件
  - 嵌套的一项 `nested()`
  - 嵌套的第二项 😀
- 第三项：Done ✅

1. 先运行 `cargo build`
2. 再运行测试
3. 最后提交

```kotlin
fun section{n}(items: List<String>): Int {{
    var total = 0
    for (item in items) {{
        // 每一项都要数一遍：{n}
        total += item.length
    }}
    return total
}}
```

| 名字 | 说明 | 数量 |
|---|---|---:|
| alpha | 第一个 🙂 | {n} |
| beta | second one, with a longer description that might need to scroll | {n * 2} |
| 伽马 | 第三个 | {n * 3} |

> 引用：这是第 {n} 节的一句引用。
> Quote continues on a second line.

---
""")
    parts.append("\n全部说完了。The end 🎉\n")
    return "".join(parts)


QUESTIONS = {"questions": [
    {"question": "选哪个颜色？🎨", "header": "颜色",
     "options": [{"label": "红（推荐）", "description": "暖色"}, {"label": "绿"}, {"label": "蓝"}]},
    {"question": "要哪些功能？", "header": "功能", "multiSelect": True,
     "options": [{"label": "日志"}, {"label": "通知"}, {"label": "导出"}]},
    {"question": "给这个项目起个名字", "header": "名字"},
]}

# 照真模型（deepseek 这一类）问人的样子：问题写得完整，选项短，说明一句话，推荐写在选项的字里。
ASK_ONE = {"questions": [
    {"question": "待办事项要存在哪里？我倾向于 SQLite，单文件、不用另装服务，以后要多人共用再换。", "header": "存储方式",
     "options": [
         {"label": "SQLite (Recommended)", "description": "单文件数据库，放在项目目录里，零配置；适合本地的小工具"},
         {"label": "JSON 文件", "description": "最简单，直接读写一个 todos.json；数据多了以后会慢"},
         {"label": "PostgreSQL", "description": "功能最全，但要另装、另启动一个服务，手机上不方便"},
     ]},
]}

ASK_MULTI = {"questions": [
    {"question": "命令行工具要支持哪些子命令？可以多选，没选的先不做。", "header": "子命令", "multiSelect": True,
     "options": [
         {"label": "add", "description": "添加一条待办，可以带截止日期"},
         {"label": "list", "description": "列出待办，默认只列没做完的"},
         {"label": "done", "description": "把一条标记为完成"},
         {"label": "export", "description": "导出成 Markdown 或者 CSV"},
     ]},
]}

ASK_TEXT = {"questions": [
    {"question": "这个项目叫什么名字？会用在命令名和 README 的标题里，最好是小写的英文。", "header": "项目名"},
]}

ASK_BIG = {"questions": [
    {"question": "界面用哪个 UI 框架来写？这个决定会影响后面所有的页面、打包的大小和以后能不能在桌面上跑。"
                 "我列了常见的几种，各自的取舍写在说明里；如果你心里已经有别的选择，选最后一项自己写。", "header": "UI 框架",
     "options": [
         {"label": "Jetpack Compose (Recommended)", "description": "Android 官方的声明式 UI，和 Kotlin 一起用最顺；"
          "不用另外的运行时，安装包最小；缺点是只能在 Android 上（桌面要另外用 Compose Multiplatform）",
          "preview": "@Composable\nfun TodoRow(todo: Todo) {\n    Row { Checkbox(todo.done, null); Text(todo.title) }\n}"},
         {"label": "Android View（XML 布局）", "description": "老办法，资料最多，但是写起来啰嗦，状态要自己同步到界面上"},
         {"label": "Flutter", "description": "一套代码跑 Android、iOS、桌面；要带 Dart 运行时和 Skia，安装包会大 4～8 MB",
          "preview": "class TodoRow extends StatelessWidget {\n  Widget build(c) => Row(children: [Checkbox(...), Text(t)]);\n}"},
         {"label": "React Native", "description": "用 JavaScript 写，生态大；要带 JS 引擎，冷启动慢一些"},
         {"label": "Kotlin Multiplatform + Compose", "description": "共用逻辑和界面，桌面也能跑；构建配置最复杂"},
         {"label": "WebView 包一个网页", "description": "最快出东西，但不像原生应用，离线和性能都差一截"},
         {"label": "Qt for Android", "description": "C++ 写，适合已经有 Qt 代码的项目；工具链很重"},
         {"label": "Godot", "description": "游戏引擎，做普通表单界面不合适，列出来只是对比"},
         {"label": "先不定，做个命令行版本", "description": "先把核心的增删改查做完，界面以后再说"},
     ]},
]}

BIG_COMMAND = 'i=1; while [ $i -le 300 ]; do echo "第 $i 行 output line $i 🙂"; i=$((i+1)); done'


# 核心不许前台的 sleep 超过 30 秒（会拒绝整条命令），所以用 timeout 掐住一个空转的 sh。
BURN_COMMAND = "timeout 120 sh -c 'while :; do :; done'; echo burned 120s, exit $?"

FILES_A = "命令写的🙂.txt"
FILES_B = "文件工具写的📝.txt"


HL_ANSWER = """十几种语言各一块 🎨

```python
@dataclass
class 配置:
    \"\"\"说明：跨行的三引号 🙂
    第二行还在字符串里 # 不是注释
    \"\"\"
    name: str = "带 \\"转义\\" 的字符串"
    count: int = 0x1F  # 行尾注释
    def total(self, items: list[int]) -> int:
        return sum(i * 2 for i in items if i > 0) or None
```

```kotlin
/**
 * 多行的块注释
 * 第二行 🎉
 */
@Composable
fun Greeting(名字: String, times: Int = 3): String {
    val text = "你好，$名字 🙂 \\"引号\\""
    return if (times > 0) text.repeat(times) else MAX_SIZE.toString()
}
```

```rust
#[derive(Debug, Clone)]
pub struct Point<T> { x: T, y: T }
impl Point<f64> {
    fn dist(&self) -> f64 { (self.x * self.x + self.y * self.y).sqrt() } // 距离
}
fn main() { println!("{:?} 🚀", Point { x: 1.5, y: -2.0 }); }
```

```js
// 行注释：中文和表情 😀
const url = `https://example.com/${path}?q=${encodeURIComponent('it\\'s')}`;
export async function load(id) { return await fetch(url).then((r) => r.json()); }
```

```ts
interface User { id: number; name: string; tags?: string[] }
const users: User[] = [{ id: 1, name: "小明", tags: ["管理员"] }];
```

```go
package main

import "fmt"

func main() {
	defer fmt.Println(`原样的字符串`, nil, 3.14)
}
```

```c
#include <stdio.h>
#define MAX 10
int main(void) { /* 块注释 */ printf("%d\\n", MAX); return 0; }
```

```bash
#!/bin/bash
export LANG=zh_CN.UTF-8
for f in "$HOME"/项目/*.kt; do grep -rn --include='*.kt' "TODO" "$f" | head -n 5; done # 找 TODO
```

```json
{"name": "litemiyu", "version": "2026.12.1", "debug": false, "tags": ["安卓", "🙂"], "size": 6.3}
```

```yaml
name: 构建
on: [push]
jobs:
  build:
    runs-on: ubuntu-latest   # 注释
    steps:
      - uses: actions/checkout@v4
```

```toml
[package]
name = "lm2"
edition = "2021"
```

```sql
SELECT name, COUNT(*) AS n FROM users WHERE created_at > '2026-01-01' GROUP BY name; -- 每个名字几个
```

```html
<div class="card" data-id="7"><!-- 注释 --><p>你好 🙂</p></div>
```

```css
.card { color: #333; margin: 0 auto; } /* 卡片 */
```

```diff
--- a/app.py
+++ b/app.py
@@ -1,2 +1,2 @@
-print("旧的")
+print("新的 ✅")
```

很长的一行：

```python
DATA = {"key_0": "value 🙂 0", "key_1": "value 🙂 1", "key_2": "value 🙂 2", "key_3": "value 🙂 3", "key_4": "value 🙂 4", "key_5": "value 🙂 5"}
```

没写语言的、写了不认识的语言的：

```
$ ./gradlew assembleRelease --max-workers=4
BUILD SUCCESSFUL in 1m 2s
```

```brainfuck
++++++++[>++++[>++>+++<<-]>+<<-]>>.
```
"""


def hl_thousand():
    """一千行的 Python 代码块：函数、注释、字符串、三引号文档，行长短不一。"""
    out = ["一千行的代码块：\n\n```python\n"]
    for k in range(1, 1001):
        m = k % 10
        if m == 1:
            out.append(f"def step_{k}(items: list[str], limit: int = {k}) -> dict:\n")
        elif m == 2:
            out.append(f'    """第 {k} 行的文档 🙂"""\n')
        elif m == 3:
            out.append(f"    # 注释：处理第 {k} 批，最多 {{limit}} 个\n")
        elif m == 4:
            out.append(f'    result = {{"name": "批次 {k}", "count": len(items), "ok": True}}\n')
        elif m == 5:
            out.append("    for i, item in enumerate(items[:limit]):\n")
        elif m == 6:
            out.append(f'        if item.startswith("#") or i > 0x{k:X}:\n')
        elif m == 7:
            out.append(f"            continue  # 跳过 {k}\n")
        elif m == 8:
            out.append(f"        result[item] = i * {k} + 3.14\n")
        elif m == 9:
            out.append("    return result\n")
        else:
            out.append("\n")
    out.append("```\n\n写完了 ✅\n")
    return "".join(out)


HL_PY = (
    '"""演示的模块 🙂\n'
    "第二行说明\n"
    '"""\n'
    "import os\n"
    "\n"
    "# 读配置\n"
    'def load(path: str = "~/配置.toml") -> dict:\n'
    "    with open(os.path.expanduser(path)) as f:\n"
    '        return {"text": f.read(), "size": 42}\n'
)

HL_RS = (
    "/* 演示\n"
    "   块注释 */\n"
    "fn main() {\n"
    '    let name = "世界";\n'
    '    println!("你好，{} 🎉", name);\n'
    "}\n"
)


def hl_files_scene(step, words=""):
    """时间线里的代码：写 .py、写 .rs、改 .rs、读 .py、跑一条命令。`SCENE-HLFILES-<名字>` 写进 hl<名字>/（重来一遍不撞上一次的文件）。"""
    import re
    m = re.search(r"SCENE-HLFILES-(\w+)", words)
    d = "hl" + (m.group(1) if m else "")
    if step == 0:
        return call(1, "write", {"file_path": f"{d}/app.py", "content": HL_PY})
    if step == 1:
        return call(2, "write", {"file_path": f"{d}/main.rs", "content": HL_RS})
    if step == 2:
        return call(3, "edit", {"file_path": f"{d}/main.rs", "edits": [
            {"old_string": '    let name = "世界";\n',
             "new_string": '    // 换成一个参数\n    let name = std::env::args().nth(1).unwrap_or("世界".into());\n'}]})
    if step == 3:
        return call(4, "read", {"file_path": f"{d}/app.py"})
    if step == 4:
        return call(5, "shell", {"command": f"cd {d} && grep -rn --include='*.py' \"def \" . | head -n 5; echo \"$PWD 完成 🎉\" # 看一眼",
                                 "description": "找函数"})
    return text("写了 `hl/app.py`、`hl/main.rs`，改了一处，读过一遍✅")


def files_scene(step):
    """在工作目录里：命令列目录、写文件、读文件；文件工具写、改、读；最后再列一次。"""
    if step == 0:
        return call(1, "shell", {"command": f"pwd; ls -la; echo '命令写的一行 🙂' > {FILES_A}; cat {FILES_A}",
                                 "description": "命令写读文件"})
    if step == 1:
        return call(2, "write", {"file_path": FILES_B, "content": "第一行\n第二行 🙂\n第三行\n"})
    if step == 2:
        return call(3, "edit", {"file_path": FILES_B, "edits": [
            {"old_string": "第二行 🙂\n", "new_string": "第二行改过了 ✅\n"}]})
    if step == 3:
        return call(4, "read", {"file_path": FILES_B})
    if step == 4:
        return call(5, "shell", {"command": f"ls -la; cat {FILES_B}", "description": "再列一次"})
    return text(f"命令和文件工具都走通了：`{FILES_A}`、`{FILES_B}`。")


def longrun_scene(msgs, words, step):
    """持续 N 分钟：从这一轮用户说话的时刻（第一次请求时记下）算起，没到时间就再来一步。"""
    import re
    m = re.search(r"SCENE-LONGRUN-(\d+)", words)
    minutes = int(m.group(1)) if m else 12
    key = words.strip()
    start = LONGRUN_START.setdefault(key, time.time())
    if time.time() - start >= minutes * 60:
        LONGRUN_START.pop(key, None)
        return text(f"持续 {minutes} 分钟的一轮做完了，一共 {step} 步。")
    lines = [(delta({"role": "assistant", "content": f"第 {step} 步，第 {i} 行……\n\n"}), 1.0) for i in range(10)]
    return lines + call(step + 1, "shell", {"command": f"sleep 20; echo 第 {step} 步 $(date +%T)",
                                            "description": f"第 {step} 步", "timeout": 60000})


LONGRUN_START = {}

MANY_FILES = 30


def many_files_scene(step):
    """连着写 MANY_FILES 个文件（一步一个），再改第一个，最后说一句。"""
    def path(i):
        deep = "app/src/main/kotlin/io/github/miyu_agent/litemiyu/ui/side/很长的目录名字📁" if i % 3 == 0 else f"笔记/第{i}章"
        name = f"侧边栏的第{i}个文件_with_a_rather_long_english_name_too_{i:02d}.kt" if i % 4 == 0 else f"notes-{i:02d}🙂.md"
        return f"{deep}/{name}"
    if step < MANY_FILES:
        return call(step + 1, "write", {"file_path": path(step), "content": "".join(f"第 {k} 行 🙂\n" for k in range(step % 7 + 1))})
    if step == MANY_FILES:
        return call(step + 1, "edit", {"file_path": path(0), "edits": [{"old_string": "第 0 行 🙂\n", "new_string": "第 0 行改过了 ✅\n"}]})
    return text(f"写了 {MANY_FILES} 个文件，又改了第一个📝")


def hold_scene(scene, step):
    """量在跑时开销的几个场面，每个都在同一个样子上停约 40 秒（量的那一段落在里面）：
    SCENE-HOLDQ    先说一句，再 40 秒什么都不出（屏幕上只有运行状态行在动，同真机上「AI 在想下一步」）；
    SCENE-HOLDCMD  先说一句，再跑一条 sleep 25 的命令（运行状态行加一步在转、用时在走），之后说一句结束；
    SCENE-HOLDTHINK 慢慢地想 40 秒（思考的字一直在滚、名字上有流光），再说一句；
    SCENE-ROLLTHINK 同 HOLDTHINK，但每一行都不一样（行号、长短不一，有的会折行）：一模一样的行录屏看不出窗口跳没跳。"""
    if scene == "SCENE-ROLLTHINK":
        topics = ["读一下配置文件", "看看 src/main 下面的目录结构，找出入口和几个主要的模块都在哪里", "跑一遍测试🧪",
                  "核对日志里的报错", "想想要改哪几处，先改最小的那一处，再看看别的地方会不会受影响"]
        think = "".join(f"第 {n} 步：{topics[n % len(topics)]}。\n" for n in range(1, 160))
        return text("想好了。", think, thought_gap=0.1)
    if scene == "SCENE-TOKTHINK":
        topics = ["先读一下 `build.gradle.kts` 里的配置", "看看 src/main 下面的目录结构，找出入口和几个主要的模块都在哪里", "跑一遍测试🧪，看哪几条没过",
                  "核对日志里的报错：**NullPointerException** at App.kt:42", "想想要改哪几处，先改最小的那一处，再看看别的地方会不会受影响",
                  "The user wants the timeline to stay light, so I should check the render path first"]
        think = "".join(f"第 {n} 步：{topics[n % len(topics)]}。\n\n" if n % 4 == 0 else f"第 {n} 步：{topics[n % len(topics)]}。"
                        for n in range(1, 400))
        return stream_text(think[:10000], "reasoning_content", piece=2, gap=0.01) + stream_text("想好了。") + [(delta({}, "stop", True), 0)]
    if scene == "SCENE-HOLDQ":
        return stream_text("我先看看现在的情况，再决定下一步怎么做。\n", gap=0.05) + \
            [(delta({"role": "assistant", "content": ""}), 40.0)] + text("好了，看完了。")
    if scene == "SCENE-HOLDCMD":
        if step == 0:
            return stream_text("我先跑一条要等一会儿的命令。\n", gap=0.05) + \
                call(1, "shell", {"command": "sleep 25 && date", "description": "等待构建完成", "timeout": 60000})
        return text("命令跑完了。")
    think = "先想一想这一步该怎么做🤔：要读哪些文件、改哪几处、怎么验证。\n" * 150
    return text("想好了。", think, thought_gap=0.1)


GLYPHS = {"MATH": "λ⁴ ∝ ≥ ∑", "CIRCLE": "① ② ③", "EMOJI": "🙂🚀", "FULL": "ａｂｃ１２", "CJK": "中文的字", "SUP": "x² m³ ⁿ", "ARROW": "→ ⇒ ✓", "TALL": "မြန်မာ བོད ཀྵ"}


def glyph_scene(kind):
    """帮手九十一：平常的英文、中文交替，隔约 90 个字夹一串回退字体的字；每 10 毫秒 1 个字（约每秒 100 个字），约 40 秒。"""
    kinds = list(GLYPHS) if kind == "ALL" else [kind]
    # 平常的字只用英文（真机上的样子：英文的思考里偶尔出一个 λ⁴）；要中文的用 CJK 那一类
    plain = ["the scattering goes with the inverse fourth power of the wavelength, so blue light ",
             "Rayleigh vs Mie, optical depth and density fluctuations in a uniform medium "]
    out, n = [], 0
    while sum(len(x) for x in out) < 4000:
        out.append(plain[n % len(plain)])
        out.append(GLYPHS.get(kinds[n % len(kinds)], "λ⁴") + " ")
        n += 1
    return stream_text("".join(out), "reasoning_content", piece=1, gap=0.01) + stream_text("想好了。") + [(delta({}, "stop", True), 0)]


def typo_doc(lang):
    """帮手九十一：看正文排版用的一篇回答（同一篇结构：标题、段落、列表、代码块、表格、引用、行内代码、粗体、链接）。"""
    if lang == "ZH":
        return """# 为什么天空是蓝色的

阳光看起来是白色的，其实是各种颜色的光混在一起。它穿过大气层时，会碰到氮气和氧气的分子。这些分子比光的波长小得多，所以散射的强度和波长的四次方成反比：波长越短，散射得越厉害。蓝光的波长大约是 450 纳米，红光大约是 650 纳米，算下来蓝光被散射的程度是红光的四倍多。

被散射的蓝光从天空的各个方向进入我们的眼睛，所以我们看到的天空是蓝色的。紫光的波长更短，散射得更多，但是太阳光里紫光本来就少，我们的眼睛对紫光也不太敏感，再加上高空的臭氧会吸收一部分，所以天空看起来是蓝色而不是紫色。

## 日出和日落为什么是红色的

太阳在地平线附近时，阳光要穿过的大气比正午时厚得多。一路上蓝光几乎都被散射掉了，剩下到达眼睛的主要是**红光和橙光**。

1. 正午：光走的路短，散射少，太阳看起来发白。
2. 傍晚：光走的路长，蓝光被散射光，太阳和周围的云发红。
3. 空气里灰尘、水汽多的时候，颜色会更浓。

### 用一小段代码算一下

```python
def ratio(blue_nm=450, red_nm=650):
    return (red_nm / blue_nm) ** 4  # 约 4.4
```

| 颜色 | 波长（纳米） | 相对散射强度 |
|---|---|---|
| 紫 | 400 | 7.0 |
| 蓝 | 450 | 4.4 |
| 红 | 650 | 1.0 |

> 云是白色的，是因为云里的水滴比光的波长大得多，各种颜色的光散射得差不多一样多。

想深入了解可以查「瑞利散射」和「米氏散射」，或者看 `docs/optics.md` 里的说明。
"""
    if lang == "TZH":
        return """先说结论：手机上读得舒服，主要看行距、段距和一行有多少个字，下面这张表是常见的几个经验值。

| 项目 | 经验值 |
|---|---|
| 中文正文的行高 | 字号的 1.6 到 1.8 倍，汉字是满格的，行距太小会显得一片黑 |
| 英文正文的行高 | 字号的 1.4 到 1.6 倍 |
| 段和段之间 | 不小于半个行高 |
| 一行的长度 | 英文 45 到 75 个字符，中文 20 到 35 个字 |
| 标题 | 上面的空比下面大，让标题贴着它管的那一段 |
| 表格 | 格子里的字离线至少半个字高，线要淡 |

表格读完以后接着是正文：如果表格和上下的段落挨得太近，看起来就像挤在一起的一大块，眼睛找不到从哪里开始读。
"""
    if lang == "TEN":
        return """In short, comfortable reading on a phone comes down to line height, paragraph spacing and line length. The table below lists the usual rules of thumb.

| Item | Rule of thumb |
|---|---|
| Line height for Chinese | 1.6 to 1.8 times the font size, because every glyph fills its square |
| Line height for English | 1.4 to 1.6 times the font size |
| Paragraph spacing | At least half a line |
| Line length | 45 to 75 characters in English, 20 to 35 in Chinese |
| Headings | More space above than below, so a heading sticks to its section |
| Tables | Keep text at least half a glyph away from the rules, and keep the rules light |

After the table the answer goes on in prose: when a table sits too close to the paragraphs around it, the whole thing reads as one crowded block and the eye cannot find where to start.
"""
    if lang == "JA":
        return """# 空が青く見える理由

太陽の光は白く見えますが、実際にはさまざまな色の光が混ざっています。大気を通るとき、光は窒素や酸素の分子にぶつかり、波長の短い青い光ほど強く散乱されます。これを「レイリー散乱」と呼びます。

## 夕焼けが赤い理由

夕方は光が大気の中を長く進むため、青い光はほとんど散乱されてしまい、**赤やオレンジの光**だけが目に届きます。

- 昼：光の通り道が短く、太陽は白っぽく見える。
- 夕方：通り道が長く、空と雲が赤く染まる。

```python
ratio = (650 / 450) ** 4  # 約 4.4
```

> 雲が白いのは、水滴が光の波長よりずっと大きいからです。
"""
    if lang == "VI":
        return """# Vì sao bầu trời có màu xanh?

Ánh sáng mặt trời trông có vẻ trắng, nhưng thực ra là sự pha trộn của nhiều màu. Khi đi qua khí quyển, ánh sáng va chạm với các phân tử khí nitơ và ôxy. Ánh sáng có bước sóng ngắn như màu xanh lam bị tán xạ mạnh hơn nhiều so với màu đỏ — hiện tượng này gọi là **tán xạ Rayleigh**.

## Vì sao hoàng hôn có màu đỏ?

Lúc hoàng hôn, ánh sáng phải đi qua một lớp khí quyển dày hơn. Phần lớn ánh sáng xanh đã bị tán xạ trên đường đi, chỉ còn lại ánh sáng đỏ và cam đến được mắt người.

- Buổi trưa: đường đi ngắn, mặt trời trông trắng.
- Buổi chiều: đường đi dài, bầu trời ửng đỏ, mây chuyển sang màu cam rực rỡ.

> Mây có màu trắng vì những giọt nước trong mây lớn hơn nhiều so với bước sóng của ánh sáng.
"""
    if lang == "FR":
        return """# Pourquoi le ciel est-il bleu ?

La lumière du Soleil paraît blanche, mais elle réunit en réalité toutes les couleurs. En traversant l'atmosphère, elle rencontre des molécules d'azote et d'oxygène bien plus petites que sa longueur d'onde : la lumière bleue, de courte longueur d'onde, est diffusée beaucoup plus fortement que la rouge. C'est la **diffusion de Rayleigh**.

## Pourquoi le coucher de soleil est-il rouge ?

Au crépuscule, la lumière traverse une épaisseur d'atmosphère bien plus grande. Presque tout le bleu a été diffusé en chemin ; il ne reste que le rouge et l'orangé, d'où ces couleurs éclatantes à l'horizon.

- À midi : trajet court, le Soleil paraît blanc.
- Le soir : trajet long, le ciel et les nuages rougissent.

> Les nuages sont blancs parce que leurs gouttelettes d'eau sont bien plus grosses que la longueur d'onde de la lumière.
"""
    if lang == "MIX":
        return """# 用 Gradle 编 Android 的 release 包

先在项目根目录跑 `./gradlew assembleRelease`，Gradle 会依次执行 compile、R8 shrink 和 sign 这几步。如果你用的是 Kotlin 2.1 和 AGP 8.7，第一次编大约要 3 到 5 分钟（取决于 CPU 和 SSD 的速度），之后有 build cache 会快很多。

## 常见的问题

1. **R8 报 OutOfMemoryError**：在 `gradle.properties` 里把 `org.gradle.jvmargs` 调到 `-Xmx4g`。
2. 签名失败（`Keystore was tampered with, or password was incorrect`）：检查 `signingConfigs` 里的密码。
3. 包太大：打开 `isMinifyEnabled = true` 和 `isShrinkResources = true`，再看 APK Analyzer 里哪个 `lib/` 最大。

```kotlin
android {
    buildTypes { release { isMinifyEnabled = true } }
}
```

| 步骤 | 耗时 | 说明 |
|---|---|---|
| compileKotlin | 92 s | 增量编译时只有几秒 |
| minifyReleaseWithR8 | 41 s | 内存不够会很慢 |

> 提示：CI 上记得缓存 `~/.gradle/caches`，可以省下一半时间。
"""
    return """# Why the sky is blue

Sunlight looks white, but it is really a mixture of every color. As it travels through the atmosphere it runs into molecules of nitrogen and oxygen that are much smaller than the wavelength of light. For particles that small, the amount of scattering grows with the inverse fourth power of the wavelength, so short wavelengths are scattered far more strongly than long ones. Blue light at about 450 nm is scattered roughly 4.4 times as much as red light at 650 nm.

That scattered blue light reaches your eyes from every direction in the sky, which is why the whole dome looks blue. Violet light is scattered even more, but the Sun emits less of it, ozone absorbs some of it high up, and our eyes are less sensitive to it, so the sky ends up looking blue rather than purple.

## Why sunsets are red

When the Sun is near the horizon, its light has to cross a much thicker slice of atmosphere. By the time it reaches you, most of the blue has been scattered away, leaving mostly **red and orange** light.

1. At noon the path is short, so the Sun looks almost white.
2. At sunset the path is long, so the Sun and nearby clouds turn red.
3. Dust, smoke and humidity make the colors deeper.

### A quick calculation

```python
def ratio(blue_nm=450, red_nm=650):
    return (red_nm / blue_nm) ** 4  # about 4.4
```

| Color | Wavelength (nm) | Relative scattering |
|---|---|---|
| Violet | 400 | 7.0 |
| Blue | 450 | 4.4 |
| Red | 650 | 1.0 |

> Clouds are white because their water droplets are much larger than the wavelength of light, so they scatter all colors about equally.

For more, look up *Rayleigh scattering* and *Mie scattering*, or read the notes in `docs/optics.md`.
"""


ROLL_TOPICS = ["读一下配置文件", "看看 src/main 下面的目录结构，找出入口和几个主要的模块都在哪里", "跑一遍测试🧪", "核对日志里的报错",
               "想想要改哪几处，先改最小的那一处，再看看别的地方会不会受影响", "/storage/emulated/0/LiteMiyu/projects/demo/src/main/kotlin/App.kt 这个文件要先读"]


def roll50_scene(scene, msgs, step):
    """帮手五十六：上面一段收起的时间线（三步，或者三十步），说一句，再一段在想约 20 秒（每 50 毫秒一段）的时间线，最后说一句。"""
    cwd = cwd_of(msgs)
    first = 30 if scene == "SCENE-ROLL50L" else 3
    pause = [(delta({"role": "assistant", "content": ""}), 0.3)]
    if step == 0:
        return stream_text("先想一下从哪里看起🤔：工作目录、配置，再跑几条命令。", "reasoning_content", piece=8, gap=0.05) + \
            call(1, "read", {"file_path": cwd})
    if step < first:
        return pause + call(step + 1, "shell", {"command": f"ls -la {cwd} | head -n {step + 2}", "description": f"第 {step} 次查看目录📁"})
    if step == first:
        return stream_text("目录看过了，我接着跑一条命令，再仔细想一想。\n", gap=0.05) + \
            call(step + 1, "shell", {"command": "sleep 1 && date", "description": "看一下时间"})
    if step == first + 1:
        think = "".join(f"第 {n} 步：{ROLL_TOPICS[n % len(ROLL_TOPICS)]}。\n" for n in range(1, 90))
        return stream_text(think, "reasoning_content", piece=8, gap=0.05) + \
            call(step + 1, "shell", {"command": "echo 想完了✅", "description": "收个尾"})
    return text("都看完了✅：目录里只有几个小文件，配置没有问题。")


def widelive_parts():
    """帮手一百三十一：每一样都是这一轮里最后、还在长的那一块时慢慢出，手指横着拖它。交回 (字, 每段几个字, 每段停几秒) 的列表。"""
    path = "/storage/emulated/0/LiteMiyu/projects/demo/src/main/kotlin/io/github/example/"
    plain = "".join(f"{k:02d} {path}Feature{k}.kt:{k * 7}: warning: unused variable 🙂 中文也在这一行里 " + "很宽很宽 " * 6 + "END\n" for k in range(1, 9))
    py = "".join(f"    result_{k:02d} = compute_something_with_a_very_long_name(\"{path}data_{k}.json\", retries={k}, verbose=True)  # 第 {k} 行🙂\n" for k in range(1, 41))
    head = "| 文件 | 行 | 严重程度 | 说明 | 建议的改法 | 负责的人 | 状态 | 备注 |\n|---|---|---|---|---|---|---|---|\n"
    rows = "".join(f"| {path}Feature{k}.kt | {k * 7} | warning⚠️ | unused variable 的说明写得很长很长 | 删掉这个变量或者改成下划线开头 | 甲乙丙丁 | 待处理 | 第 {k} 行的备注也很长🙂 |\n" for k in range(1, 13))
    inline = ("很长的一行行内代码：`" + path + "Feature1.kt:7:warning:unused-variable-with-a-very-long-identifier-name-that-keeps-going` 后面接着说话🙂。\n\n"
              "一段公式：$$\\sum_{k=1}^{n} \\frac{\\partial f_k(x_1, x_2, \\ldots, x_m)}{\\partial x_j} \\cdot \\int_0^{\\infty} e^{-t^2} dt = \\sqrt{\\pi}/2$$ 也很长。\n\n")
    return [
        ("下面几样一样一样慢慢出，每样还在长的时候横着拖它🧪。\n\n第一样：没写语言的很宽的代码块。\n\n", 12, 0.03),
        ("```\n" + plain, 6, 0.18),
        ("```\n\n第二样：写了语言的很宽、很长的代码块。\n\n```python\n", 12, 0.03),
        (py, 10, 0.05),
        ("```\n\n第三样：很宽的表格。\n\n", 12, 0.03),
        (head + rows, 6, 0.09),
        ("\n第四样：\n\n", 12, 0.03),
        (inline, 3, 0.12),
        ("都出完了✅。", 12, 0.03),
    ]


def widecode_text():
    """帮手一百二十二：一块接一块很宽的代码块，中间一行字。"""
    out = []
    for b in range(1, 41):
        out.append(f"第 {b} 块🧩：下面这块很宽，横着拖它看后半截。\n\n```\n")
        for k in range(1, 7):
            out.append(f"{b:02d}.{k} " + f"/storage/emulated/0/LiteMiyu/projects/demo-{b}/src/main/kotlin/io/github/example/Feature{k}.kt:{k * 7}: " +
                       "warning: unused variable 🙂 " * 4 + "END\n")
        out.append("```\n\n")
    return "".join(out)


def midopen_scene(msgs, step):
    """帮手一百二十二：前面一段带几种步（长思考、长输出的命令、差异），一段正文，再一步，然后约 90 秒慢慢出很长的正文。"""
    name = scene_file(msgs)
    if step == 0:
        think = "".join(f"第 {n} 点🤔：{ROLL_TOPICS[n % len(ROLL_TOPICS)]}，再和 /storage/emulated/0/LiteMiyu/projects/demo 里的对一下。\n"
                        for n in range(1, 61))
        return stream_text(think, "reasoning_content", piece=40, gap=0.01) + \
            call(1, "shell", {"command": BIG_COMMAND, "description": "打印 300 行📜"})
    if step == 1:
        return call(2, "write", {"file_path": name, "content": "第一行\n第二行 🙂\n第三行\n"})
    if step == 2:
        new = "".join(f"新加的第 {n} 行：fun feature{n}(items: List<String>) = items.filter {{ it.isNotBlank() }} ✅\n" for n in range(1, 41))
        return call(3, "edit", {"file_path": name, "edits": [{"old_string": "第二行 🙂\n", "new_string": new}]})
    if step == 3:
        return stream_text("前面几步做完了：命令的输出、写的文件、改的差异都在上面那一段里。下面再看一眼时间，然后慢慢写总结。\n", gap=0.05) + \
            call(4, "shell", {"command": "sleep 8 && date", "description": "看一下时间⏰"})
    return stream_text(long_markdown(), piece=3, gap=0.07) + [(delta({}, "stop", True), 0)]


def cwd_of(msgs):
    """核心写给模型的工作目录（`<env … cwd="…"/>`，在系统提示或者用户那一条里）。"""
    import re
    for m in msgs:
        hit = re.search(r'cwd=\\?"([^"\\]+)', said(m))
        if hit:
            return hit.group(1)
    return "/storage/emulated/0/LiteMiyu"


NOTES = "# Rust 学习计划\n\n- [ ] 安装 Rust 工具链（rustup），跑通第一个 `cargo new`\n- [ ] 掌握所有权、借用与生命周期\n" \
        "- [ ] 学会结构体、枚举、`Option` / `Result`\n- [ ] 练习 trait、泛型和集合（`Vec`、`HashMap`）\n" \
        "- [ ] 了解异步与测试：`cargo test`、`tokio`\n"


def real_scene(msgs, step):
    """照真模型：先一句话，再一串工具（路径都是绝对路径），中间思考，最后一段带格式的总结。"""
    cwd = cwd_of(msgs)
    # 重复演时 notes.md 已经在了（写入会被核心拒：没读过的已有文件），每次起一个新名字，这一轮里沿用同一个。
    name = scene_file(msgs)
    name = os.path.basename(name) if "/" in name else f"notes-{name.split('-')[-1].split('.')[0]}.md"
    pause = [(delta({"role": "assistant", "content": ""}), 1.2)]
    if step == 0:
        return stream_text("我先看看当前文件夹里有什么，然后再建笔记文件。\n", gap=0.05) + pause + call(1, "read", {"file_path": cwd})
    if step == 1:
        return pause + call(2, "shell", {"command": "sleep 3 && date", "description": "查看今天的日期"})
    if step == 2:
        think = stream_text("文件夹是空的。先建 notes.md，写 5 条 Rust 的待办，再用 cat 核对一遍。",
                            "reasoning_content", piece=6, gap=0.12)
        return think + call(3, "write", {"file_path": f"{cwd}/{name}", "content": NOTES})
    if step == 3:
        return pause + call(4, "shell", {"command": f"cat {cwd}/{name} && ls -la {cwd}", "description": "核对笔记和文件夹"})
    return text(
        "都完成了：\n\n"
        f"1. **当前文件夹**：`{cwd}` 原来是空的。\n"
        f"2. **已创建 `{name}`**，内容为 5 项 Rust 学习待办：\n\n"
        "```markdown\n" + NOTES + "```\n\n"
        "3. **今天的日期**：`date` 输出为 `Thu Dec  3 09:16:19 JST 2026`，即 **2026 年 12 月 3 日，星期四**。\n\n"
        "需要我按这个顺序帮你展开某一项的学习要点，或者把某项换成你更关心的方向吗？\n")


def png(w=48, h=32):
    """一张小的渐变图（纯 Python 写 PNG），读图片那一步用。"""
    import base64, struct, zlib
    rows = b"".join(b"\x00" + bytes(v for x in range(w) for v in (255 - x * 2, 120 + y * 2, 90 + x)) for y in range(h))
    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    raw = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(rows)) + chunk(b"IEND", b"")
    return base64.b64encode(raw).decode()


LONG_THOUGHT = ("用户想整理一下工作目录里的笔记，并且生成一张预览图。我先想清楚顺序：\n\n"
                "## 要做的\n\n1. 先 **读一遍工作目录**，看看已经有哪些文件；\n2. 用 `du`、`find` 看看大小和层级；\n"
                "3. 写一个索引文件汇总，再改一处标题；\n4. 生成 `preview.png` 并读回来核对。\n\n"
                "注意：不要动共享存储里别的应用的文件 🙂。如果命令失败了，先看退出码再决定要不要重试。"
                "另外 deepseek 有时会把路径写成相对路径，这里一律写绝对路径，免得核心猜错工作目录。\n\n"
                "Let me also double-check the long path handling: /storage/emulated/0/LiteMiyu/projects/demo/src/main/kotlin/App.kt "
                "should be shortened from the middle on a phone screen. 想到这里就差不多了，开始动手。")

MULTI = "\n".join([
    "set -e", "cd \"$PWD\"", "for f in *.md; do", "  echo \"== $f\"", "  head -n 3 \"$f\"", "done",
    "find . -maxdepth 2 -type f | sort | head -n 40", "du -sh . 2>/dev/null", "echo 完成 ✅", "date +%F"])


def timeline_scene(msgs, step):
    """时间线的大场面：一轮里十几步，各种样子都有。"""
    cwd = cwd_of(msgs)
    # 重复演时文件已经在了（写入会被核心拒：没读过的已有文件），每一轮起一个新名字（照 scene_file 的做法）
    index = "notes-index-" + scene_file(msgs).split("-")[-1].split(".")[0] + ".md"
    think = lambda t, gap=0.06: stream_text(t, "reasoning_content", piece=8, gap=gap)
    pause = [(delta({"role": "assistant", "content": ""}), 0.8)]
    plan = [
        lambda: think(LONG_THOUGHT, 0.05) + call(1, "read", {"file_path": cwd}),
        lambda: pause + call(2, "shell", {"command": f"du -sh {cwd} && find {cwd} -maxdepth 1 | wc -l", "description": "看看工作目录有多大"}),
        lambda: pause + call(3, "shell", {"command": "ls -la", "description": "列出文件"}),
        lambda: think("文件不多。先跑一段长一点的脚本，把每个 Markdown 的开头列出来。") + call(4, "shell", {"command": MULTI, "description": "列出每份笔记的开头"}),
        lambda: pause + call(5, "shell", {"command": "cat /storage/emulated/0/LiteMiyu/不存在的文件.md", "description": "读一份已经删掉的笔记"}),
        lambda: think("那份笔记不在了，没关系。写一个汇总文件。") + call(6, "write", {"file_path": f"{cwd}/{index}", "content": "# 笔记索引 📚\n\n" + "".join(f"- 第 {i} 份笔记：说明 {i}\n" for i in range(1, 13))}),
        lambda: pause + call(7, "edit", {"file_path": f"{cwd}/{index}", "edits": [{"old_string": "# 笔记索引 📚\n", "new_string": "# 笔记索引（2026-12-03 整理）📚\n\n> 自动生成，别手改。\n"}]}),
        lambda: pause + call(8, "shell", {"command": f"echo {png()} | base64 -d > {cwd}/preview.png && ls -la {cwd}/preview.png", "description": "生成预览图"}),
        lambda: pause + call(9, "read", {"file_path": f"{cwd}/preview.png"}),
        lambda: think("图没问题。顺手看一眼家目录的缓存有多大，不动它。") + call(10, "shell", {"command": "du -sh ~/.cache 2>/dev/null || echo 没有缓存", "description": "看看家目录的缓存多大"}),
        lambda: think("缓存不大，留着。最后核对一遍索引文件。", 0.04) + call(11, "read", {"file_path": f"{cwd}/{index}"}),
    ]
    if step < len(plan):
        return plan[step]()
    return text("整理好了 ✅：\n\n- 索引在 `notes-index.md`，预览图是 `preview.png`。\n"
                "- 参考：[LiteMiyu 的说明](https://github.com/miyu-agent/litemiyu)，或者直接看 https://example.com/docs/timeline?tab=1。\n"
                "- 有问题发邮件到 mailto:someone@example.com，或者打 tel:+81-3-0000-0000。\n"
                "- 中文标点后面的网址：见https://example.com/中文路径。别的协议不认：ftp://example.com/file。\n\n"
                "```sh\n# 代码块里的不认：https://example.com/in-code\n```\n")


CHART_PNG = "iVBORw0KGgoAAAANSUhEUgAAAeAAAAEsCAMAAAAsIJBoAAAADFBMVEX09vs7b9iIiIjt7/Rfr/BhAAACuUlEQVR42u3T0RFAMBRFwaD/npXgg5E4dhu45p0YAwAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAACBku2P2x3NN4DiB4wSOEzhO4DiB4wSOEzhO4DiB4wSOEzhO4DiB4wSOEzhO4DiB4wSOEzhO4DiB4wSOEzhO4DiB4wSOEzhO4DiB4wSOEzhO4DiB4wSOEzhO4DiB4wSOEzhO4DiB4wSOEzhO4DiB4wSOEzhO4DiB4wSOEzhO4DiB4wSOEzhO4DiB4wSe6I3jCzyRwHECxwkcJ3CcwHECxwkcJ3CcwHECxwkcJ3CcwHECxwkcJ3CcwHECxwkcVwnsEcWPL3D8+ALHjy9w/PgCx48vcPz4AsePL3D8+ALHjy9w/PgCx48vcPz4AsePL3D8+ALHjy9w/PgCx48vcPz4AsePL3D8+ALHjy9w/PgCx48vcPz4AsePL3D8+ALHjy9w/PgCx48vcPz4AsePL3D8+ALHjy9w/PgCx48vcPz4AsePL3D8+ALHj//JwJXDVDYEjm8IHN8QOL4hcHxD4PiGwPENgeMbAsc3BI5vCBzfEDi+IXB8Q+D4hsDxDYHjGwLHNwSObwgc3xA4viFwfEPg+IbA8Q2B4xsCxzcEjm8IHN8QOL4hcHxD4PiGwPENgeMbAsc3BI5vCBzfEDi+IXB8Q+D4hsDxDYHjGwLHNwSObwgc3xA4viFwfEPg+IbA8Q2B4xsCxzcEjm8IHN8QOL4hcHxD4PiGwPENgeMbAsc3BI5vCBzfEDi+IXB8Q+D4hsDxDYHjGwLHNwSObwgc3xA4viFwfEPg+IbA8Q2B4xsCxzcEjm8IHN8QOL4hcHxD4PiGwPENgeMbAsc3BI5vCBzfEDi+IXB8Q+D4hsDxDYHjGwLHNwSObzxkZ33HjcAH63v3nwcAAAAAAAAAAAAAAAB+4QQ0PZJxRuvm1QAAAABJRU5ErkJggg=="


def picture_facts(data):
    """一张图的类型和宽高（只认 PNG、JPEG 的头），认不出的宽高是 None。"""
    import struct
    if data[:8] == b"\x89PNG\r\n\x1a\n":
        w, h = struct.unpack(">II", data[16:24])
        return "PNG", w, h
    if data[:2] == b"\xff\xd8":
        i = 2
        while i + 9 < len(data):
            if data[i] != 0xFF:
                i += 1
                continue
            marker = data[i + 1]
            size = struct.unpack(">H", data[i + 2:i + 4])[0]
            if marker in (0xC0, 0xC1, 0xC2):
                h, w = struct.unpack(">HH", data[i + 5:i + 9])
                return "JPEG", w, h
            i += 2 + size
        return "JPEG", None, None
    return "?", None, None


def images_scene(msgs):
    """复述最后一句用户的话带了什么。"""
    import base64
    import re
    at = max((i for i, m in enumerate(msgs) if m.get("role") == "user"), default=-1)
    content = msgs[at].get("content") if at >= 0 else ""
    parts = content if isinstance(content, list) else [{"type": "text", "text": content or ""}]
    lines = []
    for p in parts:
        if p.get("type") == "image_url":
            url = (p.get("image_url") or {}).get("url", "")
            head, _, b64 = url.partition(",")
            data = base64.b64decode(b64)
            kind, w, h = picture_facts(data)
            lines.append(f"- 图片：{head.removeprefix('data:').removesuffix(';base64')}，{len(data):,} 字节，{kind} {w}×{h}")
    words = "\n".join(p.get("text", "") for p in parts if p.get("type") == "text")
    for hit in re.findall(r"An image was attached here[^\n]*", words):
        lines.append(f"- 核心换成的占位：{hit}")
    for hit in re.findall(r"<image-description[^>]*>", words):
        lines.append(f"- 看图模型的转述：{hit}")
    for hit in re.findall(r"(/[^\n`]*/附件/[^\n`]*)", words):
        lines.append(f"- 文件：`{hit.strip()}`")
    fenced = len(re.findall(r"^```", words, re.M)) // 2
    if fenced:
        lines.append(f"- 内嵌的文件内容：{fenced} 段")
    n = sum(1 for p in parts if p.get("type") == "image_url")
    head = f"收到了 {n} 张图。" if n else "这一句里没有图片内容块。"
    return text(head + "\n\n" + ("\n".join(lines) or "（别的什么都没有）") + "\n")


def pics_scene(msgs, step):
    """工具结果里的图（读工具读图）、回答里引用本机的图和网上的图。"""
    cwd = cwd_of(msgs)
    name = scene_file(msgs)
    name = os.path.basename(name).removesuffix(".b64") if "/" in name else f"chart-{name.split('-')[-1].split('.')[0]}.png"
    if step == 0:
        return stream_text("我先在工作目录里生成一张图表，再读回来看看。\n", gap=0.03) + call(
            1, "write", {"file_path": f"{cwd}/{name}.b64", "content": CHART_PNG + "\n"})
    if step == 1:
        return call(2, "shell", {"command": f"base64 -d {cwd}/{name}.b64 > {cwd}/{name} && rm {cwd}/{name}.b64 && ls -la {cwd}/{name}",
                                 "description": "生成图表 PNG"})
    if step == 2:
        return call(3, "read", {"file_path": f"{cwd}/{name}"})
    return text(
        f"图表已经生成在 `{cwd}/{name}`，四根柱子从左到右是 1～4 月的数据：\n\n"
        f"![2026 年 1～4 月的柱状图 📊]({name})\n\n"
        "作为对照，这是网上的一张图（默认不加载）：\n\n"
        "![Kotlin 的标志](https://raw.githubusercontent.com/github/explore/main/topics/kotlin/kotlin.png)\n\n"
        "还有一张只有 http 地址的：![旧图](http://example.com/old.png)\n")


def said(msg):
    content = msg.get("content")
    return json.dumps(content, ensure_ascii=False) if not isinstance(content, str) else content


ATTEMPTS = {}


def prep_scene(msgs, step):
    """SCENE-PREP：write 的参数在约 4 秒里一段段到（核心报「准备写入」），写完说一句。"""
    if step > 0:
        return text("大文件写好了📄")
    cwd = cwd_of(msgs) or "/data/local/tmp"
    args = json.dumps({"file_path": f"{cwd}/大文件📄.txt", "content": "第一行✍️\n" * 400}, ensure_ascii=False)
    head = {"index": 0, "id": "call_scene_prep", "type": "function", "function": {"name": "write", "arguments": ""}}
    out = [(delta({"role": "assistant", "content": "我来写一个大文件。\n"}), 0.05),
           (delta({"role": "assistant", "tool_calls": [head]}), 0.05)]
    piece = max(1, len(args) // 40)
    for i in range(0, len(args), piece):
        out.append((delta({"role": "assistant", "tool_calls": [{"index": 0, "function": {"arguments": args[i:i + piece]}}]}), 0.1))
    out.append((delta({}, "tool_calls", True), 0))
    return out


def prepcut_scene(msgs):
    """SCENE-PREPCUT：调用报到一半，后面又出字，截掉结束（见开头的说明）。"""
    head = {"index": 0, "id": "call_scene_prepcut", "type": "function", "function": {"name": "write", "arguments": ""}}
    out = [(delta({"role": "assistant", "tool_calls": [head]}), 0.3),
           (delta({"role": "assistant", "tool_calls": [{"index": 0, "function": {"arguments": '{"file_path": "/tmp/半截✂️.txt", "conte'}}]}), 0.5)]
    for k in range(8):
        out.append((delta({"role": "assistant", "content": f"后面又说了第 {k + 1} 段话🙂\n\n"}), 0.25))
    out.append((delta({}, "length", True), 0))
    return out


def web_scene(msgs, step):
    """自带的技能 web：技能的路径只从核心列出来的那一行取（新会话在系统提示里；会话中途装上的，核心在那一轮的话前面另交一份
    <skills-changed> 列表），读 SKILL.md，再跑 web.sh。"""
    listed = " ".join(said(m) for m in msgs if m.get("role") in ("system", "user"))
    found = re.search(r"- web: [^\n]*?\((/[^()]*/web/SKILL\.md)\)", listed)
    if not found:
        return text("核心没有列出技能 web❌")
    skill = found.group(1)
    if step == 0:
        return call(1, "read", {"file_path": skill})
    if step == 1:
        folder = skill[: -len("/SKILL.md")]
        return call(2, "shell", {"command": f'sh {folder}/web.sh search "LiteMiyu Android 联网 🌐" 3', "description": "搜一下"})
    out = said(msgs[-1]).strip().splitlines()
    return text("web.sh 的输出第一行是：「" + (out[0] if out else "（没有输出）") + "」")


def scene_and_step(msgs):
    """这一轮的记号和已经调过几次工具。用户那句话是最后一条 role=user 的消息；它后面每条带 tool_calls 的 assistant 算一步。"""
    at = None
    for i in range(len(msgs) - 1, -1, -1):
        if msgs[i].get("role") == "user":
            at = i
            break
    if at is None:
        return None, 0, ""
    # 帮手一百四十一：SUBPULSE 的子代理中途读到主会话的留言（最后一条 user 是留言），场面照它的任务那一句认，步数从那一句往后数
    for i, m in enumerate(msgs):
        if m.get("role") == "user" and "SCENE-SUBPULSE" in said(m):
            return "SCENE-SUBPULSE", sum(1 for x in msgs[i + 1:] if x.get("role") == "assistant" and x.get("tool_calls")), said(m)
    words = said(msgs[at])
    # 循环、定时触发到点交进来的那句：核心用标签包着（帮手七十四），去掉标签再认记号，原来的场面在循环里照样演
    words = re.sub(r"</?(scheduled-task|loop-wakeup|user-message)[^>]*>", "", words)  # 人往子代理说的话核心用 user-message 包着（帮手一百二十三）
    # AI 自己定节奏的循环，核心在交的那句后面加一行「Call schedule_wakeup to continue the loop.」（帮手七十六）：去掉，记号还在最后一行
    pacing = "schedule_wakeup to continue the loop." in words
    words = re.sub(r"\n[^\n]*schedule_wakeup to continue the loop\.[^\n]*", "", words)
    # AI 自己定节奏的循环到点交进来的是 AI 上一次定的那句（不带记号）：照 SCENE-PACE 演（接着定下一次），循环一直开着
    # 帮手一百零一：环境变量 FAKE_NOPACE=1 时不这样演，照平常回一句、不定下一次（看核心 LP-1 在 25 分钟后再来）
    if pacing and "SCENE-" not in words.rstrip().splitlines()[-1] and os.environ.get("FAKE_NOPACE") != "1":
        words = words.rstrip() + "\nSCENE-PACE"
    lines = words.rstrip().splitlines() or [""]
    last_line = lines[-1]
    steps = sum(1 for m in msgs[at + 1:] if m.get("role") == "assistant" and m.get("tool_calls"))
    # 带附件的话：核心把文件、图片的占位接在字的后面，记号不在最后一行，照整句认。
    for key in ("SCENE-IMAGES", "SCENE-PICS"):
        if key in words:
            return key, steps, words
    # SCENE-LONGRUN 要在 SCENE-LONG 前面认（SCENE-LONG 是它的前缀）。
    m = re.search(r"SCENE-(SEND|WATCH|SENDLATE)-[0-9a-f-]+", last_line)
    if m:
        return "SCENE-PEER", steps, words
    for key in ("SCENE-WAKE", "SCENE-PACE"):
        if key in last_line:
            return key, steps, words
    m = re.search(r"SCENE-(GLYPH|TYPO)-([A-Z]+)", last_line)
    if m:
        return m.group(0), steps, words
    if re.search(r"SCENE-SUBT-\d+", last_line):
        return "SCENE-SUBT", steps, words
    if "SCENE-FORK" in last_line:
        return "SCENE-FORK", steps, words
    if "SCENE-STOPALL" in last_line:
        return "SCENE-STOPALL", steps, words
    if re.search(r"SCENE-(TREE|TRA|TRB)", last_line):
        return "SCENE-TREE", steps, words
    if "SCENE-DEEP" in last_line:
        return "SCENE-DEEP", steps, words
    for key in ("SCENE-AGENTPULSE", "SCENE-SUBPULSE", "SCENE-AGENTWAIT", "SCENE-SIDEG", "SCENE-AGENTSG", "SCENE-AGENTS3E", "SCENE-AGENTS3", "SCENE-AGENTS2", "SCENE-AGENTS7", "SCENE-SUBFAST", "SCENE-SUBSLOW", "SCENE-SUBMID"):
        if key in last_line:
            return key, steps, words
    for key in ("SCENE-WEB", "SCENE-AGENTOPEN", "SCENE-WIDELIVE", "SCENE-WIDECODE", "SCENE-WIDE1", "SCENE-MIDOPEN", "SCENE-ROLL50L", "SCENE-ROLL50", "SCENE-JOBSUB", "SCENE-JOBS2", "SCENE-JOBAGENT", "SCENE-JOBCHATTY", "SCENE-JOBLONG", "SCENE-JOBS", "SCENE-BGSLOW", "SCENE-BG", "SCENE-CTX", "SCENE-OVER", "SCENE-RETRY", "SCENE-TOOLONG", "SCENE-PREPCUT", "SCENE-PREP", "SCENE-WAIT", "SCENE-HLFILES", "SCENE-HL1K", "SCENE-HLSLOW", "SCENE-HL", "SCENE-CODE", "SCENE-TOKTHINK", "SCENE-HOLDQ", "SCENE-HOLDCMD", "SCENE-HOLDTHINK", "SCENE-ROLLTHINK", "SCENE-TL", "SCENE-CMD1", "SCENE-IMAGES", "SCENE-PICS", "SCENE-REAL", "SCENE-ASKNH", "SCENE-ASKLATE", "SCENE-ASKMULTI", "SCENE-ASKTEXT", "SCENE-ASKBIG", "SCENE-ASK1", "SCENE-ASK3", "SCENE-LONGRUN", "SCENE-LONG", "SCENE-THINK", "SCENE-TOOLS", "SCENE-DANGER", "SCENE-FAIL", "SCENE-500",
                "SCENE-429", "SCENE-ASK", "SCENE-SLOW", "SCENE-MANYFILES", "SCENE-FILES", "SCENE-BURN"):
        if key in last_line:
            return key, steps, words
    return None, steps, words


def script(req):
    msgs = req.get("messages") or []
    scene, step, words = scene_and_step(msgs)
    last = msgs[-1] if msgs else {}
    PROMPT_TOKENS[0] = 150_000 if scene == "SCENE-OVER" else 1200
    if scene is None:
        if "Write a title" in words:
            # 帮手七十三：会话之间发话要分得清两个会话的名字（第一句里带 TITLE-A、TITLE-B）
            if "TITLE-A" in words:
                return text("甲会话🅰️ 改后端接口")
            # 帮手九十一：量一行的字动不动，两种标题开头一样（Abc测试），一种后面带要换字体的字
            if "TITLE-P" in words:
                return text("Abc测试 平常的标题")
            if "TITLE-G" in words:
                return text("Abc测试 λ⁴ ∝ ① 🙂 ａｂ မြန်")
            if "TITLE-B" in words:
                return text("乙会话🅱️ 照新的接口改前端页面和表单校验的那个很长的会话")
            return text("场面演示")
        if "Write a detailed summary of the conversation" in words:
            # 压缩上下文时核心要的摘要：慢慢回（约 6 秒），截得到「正在压缩」那一行
            return stream_text("之前的对话：用户试了几个场面🧪，助手看了工作目录、想了一下、回答了问题✅。没有没做完的事。", piece=3, gap=0.25) + [(delta({}, "stop", True), 0)]
        if "command-ended" in words and "慢慢回" in words:
            return stream_text("后台的命令做完了🐢 我慢慢核对一下：第一项没问题，第二项也没问题，第三项还要再看看，最后整体再过一遍，一切正常✅", piece=2, gap=0.45) + [(delta({}, "stop", True), 0)]
        if "command-ended" in words:
            # 慢一点出字（约 3 秒）：看得到叫醒的一轮在跑（运行状态行、停止键）
            return stream_text("后台的命令做完了，输出是「完成🎉」。我再核对一下结果，一切正常✅", piece=3, gap=0.25) + [(delta({}, "stop", True), 0)]
        return text("好的，收到了🙂")
    if scene in ("SCENE-WAKE", "SCENE-PACE"):
        return wake_scene(scene, step)
    if scene == "SCENE-STOPALL":
        return stopall_scene(step)
    if scene == "SCENE-JOBSUB":
        return jobsub_scene(step)
    if scene == "SCENE-TREE":
        return tree_scene(words, step)
    if scene == "SCENE-DEEP":
        return deep_scene(words, step)
    if scene in ("SCENE-FORK", "SCENE-AGENTPULSE", "SCENE-AGENTWAIT", "SCENE-SIDEG", "SCENE-AGENTSG", "SCENE-AGENTS2", "SCENE-AGENTS7", "SCENE-AGENTS3", "SCENE-AGENTS3E"):
        return agents_scene(scene, step)
    if scene in ("SCENE-SUBPULSE", "SCENE-SUBFAST", "SCENE-SUBSLOW", "SCENE-SUBMID", "SCENE-SUBT"):
        return sub_scene(scene, step, words)
    if scene == "SCENE-PEER":
        return peer_scene(words, step)
    if scene in ("SCENE-JOBS", "SCENE-JOBS2", "SCENE-JOBAGENT", "SCENE-JOBCHATTY", "SCENE-JOBLONG"):
        return jobs_scene(scene, step)
    if scene == "SCENE-OVER":
        return text("这一次的输入有 15 万 token，超过了窗口📏")
    if scene == "SCENE-BGSLOW":
        if step == 0:
            return stream_text("我把它放到后台去跑。\n", gap=0.03) + call(
                1, "shell", {"command": "sleep 3; echo 慢慢回🐢", "run_in_background": True, "description": "睡三秒😴"})
        return text("已经放到后台了，做完会自己报回来⏳")
    if scene == "SCENE-BG":
        if step == 0:
            return stream_text("我把它放到后台去跑。\n", gap=0.03) + call(
                1, "shell", {"command": "sleep 3; echo 完成🎉", "run_in_background": True, "description": "睡三秒😴"})
        return text("已经放到后台了，做完会自己报回来⏳")
    if scene == "SCENE-RETRY":
        if step == 0:
            n = ATTEMPTS.get(words, 0) + 1
            ATTEMPTS[words] = n
            if n <= 2:
                return "SCENE-429"
        return text("限流过去了，这次答上了🎉")
    if scene == "SCENE-TOOLONG":
        if step == 0:
            n = ATTEMPTS.get(words, 0) + 1
            ATTEMPTS[words] = n
            if n == 1:
                return "SCENE-TOOLONG"
        return text("压缩以后答上了📏")
    if scene == "SCENE-PREPCUT":
        return prepcut_scene(msgs) if step == 0 else text("截掉以后这一轮结束了✂️")
    if scene == "SCENE-PREP":
        return prep_scene(msgs, step)
    if scene == "SCENE-WAIT":
        return [(delta({"role": "assistant"}), 30)] + text("等了好久才开口🐢")
    if scene == "SCENE-HL":
        return stream_text(HL_ANSWER, piece=24, gap=0.02) + [(delta({}, "stop", True), 0)]
    if scene == "SCENE-HLSLOW":
        return stream_text(HL_ANSWER, piece=5, gap=0.06) + [(delta({}, "stop", True), 0)]
    if scene == "SCENE-HL1K":
        return stream_text(hl_thousand(), piece=24, gap=0.02) + [(delta({}, "stop", True), 0)]
    if scene == "SCENE-HLFILES":
        return hl_files_scene(step, words)
    if scene == "SCENE-CODE":
        return text("`date` 的输出：\n\n```\nThu Dec  3 18:17:24 JST 2026\n```\n\n第一行很长的一段：\n\n```\n"
                    "/storage/emulated/0/LiteMiyu/projects/demo/src/main/kotlin/io/github/example/App.kt:42: warning: unused variable 🙂\n"
                    "second line\n```\n\n写了语言的：\n\n```kotlin\nfun main() = println(\"hi\")\n```\n")
    if scene in ("SCENE-TOKTHINK", "SCENE-HOLDQ", "SCENE-HOLDCMD", "SCENE-HOLDTHINK", "SCENE-ROLLTHINK"):
        return hold_scene(scene, step)
    if scene == "SCENE-MIDOPEN":
        return midopen_scene(msgs, step)
    if scene == "SCENE-AGENTOPEN":
        if step == 0:
            return stream_text("我派一个子代理去细看。\n", gap=0.03) + call(1, "subagent", {"description": "细看改动🔍", "prompt": "照描述做。\nSCENE-MIDOPEN"})
        return text("子代理派出去了，做完会报回来⏳")
    if scene == "SCENE-WIDELIVE":
        return [e for words, piece, gap in widelive_parts() for e in stream_text(words, piece=piece, gap=gap)] + [(delta({}, "stop", True), 0)]
    if scene == "SCENE-WIDE1":
        digits = "0123456789" * 25
        nums = ",".join(str(k) for k in range(1, 121))
        tall = "\n".join(f"第{k:02d}行 " + ",".join(str(j) for j in range(1, 61)) for k in range(1, 41))
        return text(f"```\n{digits}\n```\n\n```\n{nums}\n```\n\n第一行刚好伸到右上角：\n\n```\n"
                    "/storage/emulated/0/LiteMiyu/abcd.kt:42\nsecond 🙂\n```\n\n很高的一块：\n\n```\n" + tall + "\n```\n")
    if scene == "SCENE-WIDECODE":
        return stream_text(widecode_text(), piece=18, gap=0.035) + [(delta({}, "stop", True), 0)]
    if scene in ("SCENE-ROLL50", "SCENE-ROLL50L"):
        return roll50_scene(scene, msgs, step)
    if scene == "SCENE-LONG":
        return text(long_markdown())
    if scene and scene.startswith("SCENE-GLYPH-"):
        return glyph_scene(scene[len("SCENE-GLYPH-"):])
    if scene and scene.startswith("SCENE-TYPO-"):
        return stream_text(typo_doc(scene[len("SCENE-TYPO-"):]), piece=40, gap=0.01) + [(delta({}, "stop", True), 0)]
    if scene == "SCENE-REAL":
        return real_scene(msgs, step)
    if scene == "SCENE-TL":
        return timeline_scene(msgs, step)
    if scene == "SCENE-CTX":
        PROMPT_TOKENS[0] = 3000 if step == 0 else 5200
        if step == 0:
            return call(1, "shell", {"command": "ls -la", "description": "看看工作目录"})
        # 第二次照真的供应商（DeepSeek、OpenCode Go）的报法：用量单独一条、choices 是空的，带缓存命中
        out = stream_text("看过了，工作目录里有几个小文件📁") + [(delta({}, "stop"), 0)]
        u = dict(usage(), prompt_tokens_details={"cached_tokens": 5120}, prompt_cache_hit_tokens=5120)
        return out + [({"choices": [], "usage": u}, 0)]
    if scene == "SCENE-WEB":
        return web_scene(msgs, step)
    if scene == "SCENE-CMD1":
        if step == 0:
            return call(1, "shell", {"command": "ls -la && du -sh .", "description": "看看工作目录有多大"})
        return text("工作目录里只有几个小文件，一共不到 1 MB。")
    if scene == "SCENE-IMAGES":
        return images_scene(msgs)
    if scene == "SCENE-PICS":
        return pics_scene(msgs, step)
    if scene == "SCENE-THINK":
        # 思考出得慢一点（约 4 秒），界面上看得到「思考中」。
        return text("想好了：答案是 **42**。", "先想一想这个问题🤔。" * 8 + "\n第二段思考：比较几种做法，选最简单的那种。",
                    thought_gap=0.25)
    if scene == "SCENE-TOOLS":
        name = scene_file(msgs)
        if step == 0:
            return [(delta({"role": "assistant", "reasoning_content": "先跑命令看看输出🤔"}), 0.1)] + call(
                1, "shell", {"command": BIG_COMMAND, "description": "打印 300 行"})
        if step == 1:
            return call(2, "write", {"file_path": name, "content": "第一行\n第二行 🙂\n第三行\n"})
        if step == 2:
            return call(3, "edit", {"file_path": name, "edits": [
                {"old_string": "第二行 🙂\n", "new_string": "第二行改过了 ✅\n新加的一行\n"}]})
        if step == 3:
            return call(4, "read", {"file_path": name})
        return text(f"四件工具都做完了：跑了命令、写了 `{name}`、改了一处、读回来核对过。")
    if scene == "SCENE-DANGER":
        # 帮手一百三十三：主线 HZ-3 起没有拦截了，命令会真的跑：这里只列家目录（什么都不删），给造旧日志当底子
        if step == 0:
            return call(1, "shell", {"command": "ls -d ~", "description": "删除家目录"})
        return text("这一步在旧日志里改成了被拦下的样子；现在的核心照常执行命令。")
    if scene == "SCENE-FAIL":
        if step == 0:
            return call(1, "shell", {"command": "ls /no-such-dir-scene", "description": "列出不存在的目录"})
        return text("命令失败了：目录不存在。")
    if scene == "SCENE-ASK1":
        if step == 0:
            return call(1, "shell", {"command": "ls -la /storage/emulated/0/LiteMiyu", "description": "看看工作目录里有什么"})
        if step == 1:
            return call(2, "ask_user", ASK_ONE)
        if step == 2:
            return call(3, "shell", {"command": "mkdir -p todo-cli/src && cd todo-cli && touch src/main.py README.md && ls -R",
                                     "description": "建项目的目录"})
        return text("好的，用你选的方式。项目的目录已经建好了：\n\n- `todo-cli/src/main.py`\n- `todo-cli/README.md`\n\n你的回答：\n\n```\n"
                    + said(msgs[-3])[:600] + "\n```")
    if scene in ("SCENE-ASKMULTI", "SCENE-ASKTEXT", "SCENE-ASKBIG", "SCENE-ASK3", "SCENE-ASKNH"):
        if step == 0:
            asked = {"SCENE-ASKNH": {"questions": [{k: v for k, v in q.items() if k != "header"} for q in ASK_ONE["questions"] + QUESTIONS["questions"]]},
                     "SCENE-ASKMULTI": ASK_MULTI, "SCENE-ASKTEXT": ASK_TEXT, "SCENE-ASKBIG": ASK_BIG,
                     "SCENE-ASK3": {"questions": ASK_ONE["questions"] + ASK_MULTI["questions"] + ASK_TEXT["questions"]}}[scene]
            return call(1, "ask_user", asked)
        return text("收到，照你的回答来做。\n\n```\n" + said(last)[:800] + "\n```")
    if scene == "SCENE-ASK":
        if step == 0:
            return call(1, "ask_user", QUESTIONS)
        return text("你的回答是：\n\n```\n" + said(last)[:600] + "\n```")
    if scene == "SCENE-SLOW":
        return "slow"
    if scene == "SCENE-FILES":
        return files_scene(step)
    if scene == "SCENE-MANYFILES":
        return many_files_scene(step)
    if scene == "SCENE-LONGRUN":
        return longrun_scene(msgs, words, step)
    if scene == "SCENE-ASKLATE":
        if step == 0:
            wait = [(delta({"role": "assistant", "content": f"先想一想（{i}）……\n\n"}), 1.0) for i in range(8)]
            return wait + call(1, "ask_user", QUESTIONS)
        return text("收到回答了。")
    if scene == "SCENE-BURN":
        if step == 0:
            return call(1, "shell", {"command": BURN_COMMAND, "description": "占满 CPU 两分钟", "timeout": 180000})
        return text("占满 CPU 的命令跑完了。")
    if scene in ("SCENE-500", "SCENE-429"):
        return scene
    return text("好的。")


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
            out.write(json.dumps({"t": time.time(), "model": req.get("model"), "cwd": cwd_of(msgs), "last": msgs[-1]},
                                 ensure_ascii=False) + "\n")
        events = script(req)
        if events == "SCENE-TOOLONG":
            body = json.dumps({"error": {"message": "This model's maximum context length is 128000 tokens. However, your messages "
                               "resulted in 130000 tokens.", "type": "invalid_request_error", "code": "context_length_exceeded"}}).encode()
            self.send_response(400)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        if events in ("SCENE-500", "SCENE-429"):
            code = 500 if events == "SCENE-500" else 429
            body = json.dumps({"error": {"message": f"fake provider error {code}", "type": "server_error"}}).encode()
            self.send_response(code)
            self.send_header("Content-Type", "application/json")
            if code == 429:
                self.send_header("Retry-After", "1")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        if events == "slow":
            events = [(delta({"role": "assistant", "content": f"第 {i} 段……\n\n"}), 0.5) for i in range(120)]
            events.append((delta({}, "stop", True), 0))
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Connection", "close")
        self.end_headers()
        try:
            for e, gap in events:
                self.wfile.write(f"data: {json.dumps(e, ensure_ascii=False)}\n\n".encode())
                self.wfile.flush()
                if gap:
                    time.sleep(gap)
            self.wfile.write(b"data: [DONE]\n\n")
            self.wfile.flush()
        except (BrokenPipeError, ConnectionResetError):
            pass
        self.close_connection = True

    def do_GET(self):  # noqa: N802
        # 取模型列表（核心加供应商、刷新模型时调 GET <base_url>/models）：OpenAI 的形状，两个模型（或者再多给一些）。
        if self.path.split("?")[0].endswith("/models"):
            with open(LOG, "a") as f:
                f.write(json.dumps({"GET": self.path}) + "\n")
            body = json.dumps({"object": "list", "data": [{"id": m, "object": "model"} for m in model_ids()]}).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        self.send_response(404)
        self.send_header("Content-Length", "0")
        self.end_headers()

    def log_message(self, *_a):
        pass


http.server.ThreadingHTTPServer(("127.0.0.1", PORT), H).serve_forever()
