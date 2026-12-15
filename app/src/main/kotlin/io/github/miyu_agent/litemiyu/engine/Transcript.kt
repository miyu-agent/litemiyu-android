package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ReplayTimes
import io.github.miyu_agent.litemiyu.acp.SlashResult
import io.github.miyu_agent.litemiyu.acp.TurnUsage
import io.github.miyu_agent.litemiyu.markdown.MarkdownStream

/**
 * 一个会话的消息列表，照核心发来的先后一条一条改（不是线程安全的：Engine 只在自己的单线程上调它）。
 *
 * [snapshot] 交回不可变的一份：没变的行原样交回同一个实例；正在增长的回答只重解析最后一块（[MarkdownStream]）。
 * 思考的字先攒在 StringBuilder 里，取快照时才拼成字符串，免得一段一段加时反复复制。
 *
 * @param clock 墙上时间（毫秒），记每一步的开始、结束。
 */
class Transcript(private val clock: () -> Long) {
    internal val items = ArrayList<ChatItem>()
    internal var turn = 0; private var piece = 0; internal var notices = 0

    /**
     * 分段载入时前面接上的更早的几段（[prepend]，各自重放好的行，只读）：[snapshot] 交回它们在前、[items] 在后。撤回点到它们里面的一句时
     * 从那里截（[dropFrom]）。
     */
    internal val older = ArrayList<ChatItem>()

    /**
     * 分段载入（[coreKeys]）：重放里开一轮时本地的 [turn] 取核心的轮号（[tag] 是正在并进来的这一条带的轮号；轮号只往上长，同一轮同一个数），
     * 各行的 key 跟着它走：段和段之间不撞，游标失效重新载入以后同一轮还是同一个 key（列表照 key 留着位置）。现场开的轮照旧加一（比重放的都大）。
     * 一段开头、它的第一轮以前的行（[startPage]）用一个负数当 turn，段和段不撞。整份载入不用（同以前）。
     */
    internal var coreKeys = false
    internal var tag: Long? = null
        set(v) {
            if (v != null && v != field) tagged++
            field = v
            if (v != null && firstTag == null) firstTag = v
        }

    /** 重放来的这一份里见过几轮（带的轮号换了几次；游标失效重新载入时照它要，[Engine.reloadPaged]）。 */
    internal var tagged = 0

    /** 手里最早那一轮的轮号（分段载入时：重放、接上的段里最早的一条带的）；跳转时往后取到它为止（[Engine.reach]）。 */
    internal var firstTag: Long? = null
    internal var pageStart = 0

    /** 正在增长的回答：它的块占 items 的 [answerStart] 到末尾。 */
    internal var answer: MarkdownStream? = null
    private var answerKey = ""
    internal var answerStart = 0

    /** 正在进行的那一段时间线在 items 里的位置；步子先放在 [segment] 里，取快照时才做成 [ChatItem.Steps]。 */
    internal var segment: ArrayList<Step>? = null
    private var segmentKey = ""
    internal var segmentIndex = -1
    internal var segmentDirty = false

    /** 正在攒的思考（[segment] 的最后一步）；载入的历史带着想完的时刻的记在 [thoughtEnd]。 */
    internal var thought: StringBuilder? = null
    private var thoughtEnd: Long? = null

    /** 前面几段里的工具调用：编号 → 那一段的 key（工具的结果可能晚到）。 */
    internal val stepHome = HashMap<String, String>()

    /** 已经留了记录的提问（ask_user 那一步的编号）。 */
    private val asked = HashSet<String>()

    /** 这一轮是界面发起的（不是载入的历史），开始的时刻。 */
    internal var turnStartedAt: Long? = null

    /** 这一轮用户那句话在 items 里的位置（一轮结束时把这一轮的时间线标成「这一轮结束了」）。 */
    internal var turnStart = -1

    /** 这一轮回答的原文（几段回答之间空一行），「复制」用。 */
    internal val turnAnswer = StringBuilder()

    /** 核心的这一轮的用量比这一轮结束先到了（界面发起的轮）：先记着，结束时放进脚注。 */
    internal var earlyUsage: TurnUsage? = null

    /** 最近加脚注（`f$turn`）时是第几轮（[turnUsage]）；[clear] 以后是 -1。 */
    internal var footerTurn = -1

    /**
     * 这一轮是一条斜杠命令（[SlashNotice]：`/compact`、`/clear`）：不画你的那句话、不画回答和收尾行；没带结果标记的字攒在这里，一轮结束时
     * 换成一行系统说明（[flushSlash]）。[slashDone] 是上一个这样的轮（它后来的用量不加收尾行）。
     */
    internal var slash: StringBuilder? = null
    internal var slashDone = -1

    /** 上一轮界面发起的、已经结束的那一轮的脚注（它的用量在 session/prompt 的回答之后才到，这时排队的下一轮可能已经开始了）。 */
    internal var lastFooterKey: String? = null

    val isEmpty: Boolean get() = items.isEmpty() && older.isEmpty()


    /**
     * 用户的话（界面发的，或者载入时重放的）。前一轮没收尾的照「没有脚注」收掉。[pictures]、[files] 是界面发的这句话带的附件
     * （图片在本机的文件、文件的小条）。载入时重放的图：[pictures] 是还在的文件，[inline] 是带数据的，[missing] 是文件已经不在了的张数。
     */
    fun userMessage(
        text: String,
        images: Int = 0,
        live: Boolean = false,
        pictures: List<String> = emptyList(),
        files: List<SentFile> = emptyList(),
        inline: List<ToolPicture> = emptyList(),
        missing: Int = 0,
        coreTurn: Long? = null,
        command: Boolean = false,
    ) {
        val count = maxOf(images, pictures.size + inline.size + missing)
        val last = items.lastOrNull()
        // 重放时同一轮的几块轮号相同；轮号不同的是下一句（两句之间没有回答也分开画）
        if (!live && last is ChatItem.User && answer == null && segment == null && (coreTurn == null || last.turn == null || last.turn == coreTurn)) {
            // 重放时同一句话分成几段来的（字、一张一条的图），并到一起。挨着的两句字（往子代理连说的两句被同一次请求带上，核心一句一条）
            // 中间空一行，同排着的几句一起发（[Engine.drainAll]）
            items[items.size - 1] = last.copy(
                text = if (last.text.isNotEmpty() && text.isNotEmpty()) last.text + "\n\n" + text else last.text + text,
                images = last.images + count,
                pictures = last.pictures + pictures,
                files = last.files + files,
                inline = last.inline + inline,
                missing = last.missing + missing,
                turn = last.turn ?: coreTurn,
            )
            return
        }
        newTurn(if (live || liveTurns) clock() else null)
        if (command) {
            slash = StringBuilder()
            return
        }
        items.add(ChatItem.User("u$turn", text, count, pictures, files, inline, missing, coreTurn))
    }

    /**
     * 核心自己开的一轮（[ChatItem.Woke] 打头）：同界面发的一轮，有用时、有脚注。现场（[live]）和载入旧会话时的重放（核心另带
     * `_meta.litemiyu.woke`，[Updates]）走这一处，画成同一个样子；重放的没有用时（同重放的你说的话）。
     */
    fun wokeTurn(lines: List<String>, jobs: List<String?> = emptyList(), live: Boolean = true, sessions: List<String?> = emptyList(), fulls: List<String?> = emptyList()) {
        newTurn(if (live || liveTurns) clock() else null)
        items.add(ChatItem.Woke("w$turn", lines, jobs, sessions, fulls))
    }

    /** 开新的一轮（[started] 是界面看着开始的时刻，载入的历史是 null）。 */
    internal fun newTurn(started: Long?, start: Int = items.size) {
        closeLive()
        flushSlash()
        val t = tag
        turn = if (coreKeys && t != null && t > turn && t <= Int.MAX_VALUE) t.toInt() else turn + 1
        piece = 0
        notices = 0
        turnStartedAt = started
        turnStart = start
        turnAnswer.setLength(0)
        earlyUsage = null
        slash = null
    }

    /** 回答的一段字；带着 `/compact`、`/clear` 的结果标记（[notice]）的画成一行系统说明（[slashResult]）。 */
    fun messageChunk(text: String, notice: SlashResult? = null) {
        if (notice != null) return slashResult(text, notice)
        if (text.isEmpty()) return
        slash?.let {
            it.append(text)
            return
        }
        var a = answer
        if (a == null) {
            closeSegment()
            a = MarkdownStream()
            answer = a
            answerKey = "t$turn.${piece++}"
            answerStart = items.size
        }
        a.append(text)
    }

    /** 思考的一段字；载入的历史带着时刻的（[times]，docs/01 第七节）照它记起止，写用时。 */
    fun thoughtChunk(text: String, times: ReplayTimes? = null) {
        if (text.isEmpty()) return
        closeAnswer()
        val seg = openSegment()
        val t = thought
        times?.endedAt?.let { thoughtEnd = it }
        if (t != null) {
            t.append(text)
        } else {
            thought = StringBuilder(text)
            val at = times?.startedAt ?: clock()
            val timed = turnStartedAt != null || times?.startedAt != null
            seg.add(Step("${segmentKey}.th${seg.size}", StepKind.THOUGHT, null, "", null, null, null, StepStatus.RUNNING, "", emptyList(), null, at, null, timed = timed))
        }
        segmentDirty = true
    }

    /** 一个工具调用开始了（[step] 由 [Steps.fromCall] 做好；载入的历史带着时刻的 [timed]）。同一个编号再来一次的照更新办。 */
    fun toolCall(step: Step, timed: Boolean = false) {
        val shown = if (turnStartedAt == null && !timed) step.copy(timed = false) else step
        // 经命令调的工具：挂到外层 `shell` 那一步下面（外层不在手里的照一步画）
        val outer = outerOf(step.id)
        if (outer != null) {
            update(outer) { o ->
                if (o.inner.any { it.id == step.id }) o.copy(inner = o.inner.map { if (it.id == step.id) Steps.mergeCall(it, step) else it })
                else o.copy(inner = o.inner + shown)
            }
            return
        }
        if (stepHome.containsKey(step.id) || segment?.any { it.id == step.id } == true) {
            update(step.id) { Steps.mergeCall(it, step) }
            return
        }
        closeAnswer()
        val seg = openSegment()
        closeThought()
        seg.add(shown)
        stepHome[step.id] = segmentKey
        segmentDirty = true
    }

    /** 一个工具调用变了。找不到的（重放时发起的那一条缺了）当成一个新的工具调用。 */
    fun toolUpdate(id: String, change: (Step) -> Step, orNew: () -> Step) {
        val outer = outerOf(id)
        if (outer != null) {
            var found = false
            update(outer) { o -> o.copy(inner = o.inner.map { if (it.id == id) change(it).also { found = true } else it }) }
            if (!found) toolCall(orNew())
            return
        }
        if (!update(id, change)) toolCall(orNew())
        recordAsk(id)
    }

    /**
     * ask_user 那一步做完了（答了、取消了）：时间线那一段在这里断开，后面放一条记录（miyu-web 的「了结以后留下的」夹在这一轮里，
     * 不跟着那一段收起）；之后的步子另起一段。核心 027f0ce（clitools）起没有 ask_user 了，只有载入旧会话时核心重放的
     * tool_call、tool_call_update 走到这里。
     */
    private fun recordAsk(id: String) {
        val seg = segment ?: return
        val s = seg.firstOrNull { it.id == id } ?: return
        if (id in asked) return
        val record = AskRecords.of(s) ?: return
        asked += id
        val key = "$segmentKey.ask"
        closeSegment()
        items.add(ChatItem.Asked(key, record))
    }

    /**
     * 内层卡片写的外层编号 → 手里那一步的编号，只给核心 027f0ce 及以前用：现场的外层那一步先报「准备」，编号一直是准备时的
     * （`<行>/~<第几次请求>.<第几个>`），内层卡片的编号却照真的调用编号写（`<行>/call_x.i<n>`；实测，h154 runs/t1-a）。
     * 核心 2c5894d（AD-108）起内层编号的前半段就是外层卡片的编号（准备过的是 `<行>/~…`），照编号挂；载入时两边都是真的编号。
     */
    private val innerHome = HashMap<String, String>()

    /** 见过前半段是准备时编号（`/~`）的内层卡片：核心照外层卡片的编号写内层（AD-108），不再照同一行猜。 */
    private var innerIdsFollowOuter = false

    /**
     * 经命令调的工具的卡片 [id] 挂在手里的哪一步下面：写的那个编号在手里的照它。不在的：前半段是准备时的编号、或者已经见过这样的
     * （核心 AD-108 起）是 null（后台命令里调的、外层不在这一段的，照一步画）；别的（旧核心的现场，外层是准备时的编号）照这一段里
     * 同一行（编号 `/` 前面那一截相同）、准备过、还在跑的那条命令（同一行有几条在跑的取最晚开始的），记下以后同一个外层都照它。
     * 都没有的是 null。
     */
    private fun outerOf(id: String): String? {
        val written = Steps.outerOf(id) ?: return null
        if ("/~" in written) innerIdsFollowOuter = true
        if (holds(written)) return written
        if (innerIdsFollowOuter) return null
        innerHome[written]?.let { return it }
        val line = written.substringBefore('/', "")
        if (line.isEmpty()) return null
        val found = segment?.lastOrNull { it.kind == StepKind.COMMAND && it.id.startsWith("$line/~") && it.unfinished() } ?: return null
        innerHome[written] = found.id
        return found.id
    }

    /** 编号是 [id] 的一步在手里（在进行的那一段、前面几段里）。 */
    private fun holds(id: String): Boolean = stepHome.containsKey(id) || segment?.any { it.id == id } == true

    private fun update(id: String, change: (Step) -> Step): Boolean {
        val seg = segment
        if (seg != null) {
            val k = seg.indexOfFirst { it.id == id }
            if (k >= 0) {
                seg[k] = change(seg[k])
                segmentDirty = true
                return true
            }
        }
        val home = stepHome[id] ?: return false
        val at = items.indexOfLast { it.key == home }
        val item = items.getOrNull(at) as? ChatItem.Steps ?: return false
        items[at] = item.copy(steps = item.steps.map { if (it.id == id) change(it) else it })
        return true
    }

    // 子代理的对话照现场开轮、切进去那一刻在跑的那一轮收尾行不写用时（TranscriptAgents.kt）
    internal var liveTurns = false; internal var untimed = false
    /** 这一轮结束了。界面发起的轮加一行脚注；载入的历史不加（没有用时）。 */
    fun finishTurn(outcome: TurnOutcome, model: String?) {
        closeLive()
        if (slash != null) {
            // 命令没回结果就出错了的（核心回了错误）：写出原因；被停下的照终端不说话
            if (outcome is TurnOutcome.Failed && slashDone != turn && slash?.isBlank() == true) slash?.append(outcome.message)
            flushSlash(failed = outcome is TurnOutcome.Failed)
            turnStartedAt = null
            return
        }
        // 这一轮的时间线：「这一轮还在跑」改成结束（界面上自动收起）。只换这几行，别的行原样。
        if (turnStart >= 0) {
            for (k in turnStart until items.size) {
                val row = items[k]
                if (row is ChatItem.Steps && row.turnRunning) items[k] = row.copy(turnRunning = false)
            }
        }
        val started = turnStartedAt ?: return
        val now = clock()
        items.add(ChatItem.Footer("f$turn", now, model, (now - started).takeUnless { untimed }, outcome, earlyUsage, turnAnswer.toString()))
        footerTurn = turn
        untimed = false
        lastFooterKey = if (earlyUsage == null) "f$turn" else null
        earlyUsage = null
        turnStartedAt = null
    }

    /** 这一轮还在进行时，正在进行的工具调用（核心退出了）都算失败。 */
    fun abandonRunning() {
        val seg = segment ?: return
        val now = clock()
        closeThought()
        for (k in seg.indices) {
            val s = seg[k]
            val inner = s.inner.map { if (it.status == StepStatus.RUNNING || it.status == StepStatus.PENDING) it.copy(status = StepStatus.FAILED, endedAt = now) else it }
            if (s.status == StepStatus.RUNNING || s.status == StepStatus.PENDING) {
                seg[k] = s.copy(status = StepStatus.FAILED, endedAt = now, inner = inner)
            } else if (inner != s.inner) {
                seg[k] = s.copy(inner = inner)
            }
        }
        segmentDirty = true
    }

    fun clear() {
        items.clear()
        older.clear()
        tag = null
        firstTag = null
        tagged = 0
        pageStart = 0
        answer = null
        segment = null
        thought = null
        stepHome.clear()
        innerHome.clear()
        asked.clear()
        slash = null
        newTurn(null, start = -1)
        turn = 0
        lastFooterKey = null
        slashDone = -1
        footerTurn = -1
    }

    /** 不可变的一份。没变的行是同一个实例。 */
    fun snapshot(): List<ChatItem> {
        materializeSegment(live = true)
        materializeAnswer(live = true)
        if (older.isEmpty()) return ArrayList(items)
        val all = ArrayList<ChatItem>(older.size + items.size)
        all.addAll(older)
        all.addAll(items)
        return all
    }

    private fun openSegment(): ArrayList<Step> {
        segment?.let { return it }
        val seg = ArrayList<Step>()
        segment = seg
        segmentKey = "t$turn.${piece++}"
        segmentIndex = items.size
        items.add(ChatItem.Steps(segmentKey, emptyList(), true, turnRunning = turnStartedAt != null))
        return seg
    }

    private fun closeThought() {
        val t = thought ?: return
        val seg = segment ?: return
        val k = seg.indexOfLast { it.kind == StepKind.THOUGHT }
        if (k >= 0) seg[k] = seg[k].copy(text = t.toString(), status = StepStatus.DONE, endedAt = thoughtEnd ?: clock())
        thought = null
        thoughtEnd = null
        segmentDirty = true
    }

    private fun closeSegment() {
        if (segment == null) return
        closeThought()
        materializeSegment(live = false)
        segment = null
    }

    private fun closeAnswer() {
        val a = answer ?: return
        materializeAnswer(live = false)
        if (turnAnswer.isNotEmpty()) turnAnswer.append("\n\n")
        turnAnswer.append(a.text().trim())
        answer = null
    }

    internal fun closeLive() {
        closeAnswer()
        closeSegment()
    }

    private fun materializeSegment(live: Boolean) {
        val seg = segment ?: return
        val old = items[segmentIndex] as ChatItem.Steps
        if (!segmentDirty && old.live == live) return
        val steps = ArrayList(seg)
        val t = thought
        if (t != null && steps.isNotEmpty()) {
            val k = steps.size - 1
            steps[k] = steps[k].copy(text = t.toString())
        }
        items[segmentIndex] = old.copy(steps = steps, live = live)
        segmentDirty = false
    }

    private fun materializeAnswer(live: Boolean) {
        val a = answer ?: return
        val blocks = a.blocks()
        // 原来的那几行：块是同一个实例、live 一样的，原样留着。
        val old = ArrayList(items.subList(answerStart, items.size))
        while (items.size > answerStart) items.removeAt(items.size - 1)
        for ((k, block) in blocks.withIndex()) {
            val isLive = live && k == blocks.size - 1
            val prev = old.getOrNull(k) as? ChatItem.Answer
            items.add(
                if (prev != null && prev.block === block && prev.live == isLive) prev
                else ChatItem.Answer("$answerKey.$k", block, isLive),
            )
        }
    }
}
