package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpClient
import io.github.miyu_agent.litemiyu.acp.HistoryPage
import io.github.miyu_agent.litemiyu.acp.OpenedSession
import io.github.miyu_agent.litemiyu.acp.Replay
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.SessionUpdate
import io.github.miyu_agent.litemiyu.acp.staleCursor
import io.github.miyu_agent.litemiyu.acp.turnTag
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 分段载入（核心带 `_meta.litemiyu.history` 时，docs/01 第三十六节、docs/02 第三十一节）：打开会话只重放最近一段（[PAGE_TURNS] 轮），
// 往上翻快到头时照游标取更早的一段接在前面（[loadOlder]）。旧的核心（握手里没有 history）照旧整份重放，这里的都不走。
// 和 Engine.kt 是一个东西，只是分开放；线程的规矩同 Engine：活都交给 scope。

/**
 * 一个分段载入的会话往前取到哪了（[Chat.paging]）：[before] 是手里最早那一段前面的游标、[more] 更早的还有没有；[turns] 手里大约有几轮
 * （游标失效重新载入时照它要，[reloadPaged]）；[loading] 在取、[failed] 上一次取不成的原因（核心的原话）。
 */
internal class Paging(var before: String?, var more: Boolean, var turns: Int) {
    var loading = false
    var failed: String? = null

    /** 载入时补段（[Engine.afterLoad]）碰上游标失效：补完放开以后再原地重新载入。 */
    var stale = false

    /**
     * 原地重新载入时从原来那一份接过来的更早的行（[keepOlder]）最早是这一轮：再往前取的时候（[before] 是核心这次给的、接过来的那些行后面的游标），
     * 这一轮和以后的跳过去（手里已经有），取到比它早的才接上。null：没有接过来的。
     */
    var skipFrom: Long? = null
}

/** 分段载入时 session/load 带的 `replay`：最近 [turns] 轮，最多约 [bytes] 字节（核心至少给一轮）。 */
internal fun Engine.replayFor(turns: Int = PAGE_TURNS, bytes: Long = PAGE_BYTES): Replay? = if (paged) Replay(turns.coerceIn(1, MAX_TURNS), bytes) else null

/** 载入以前：分段载入的这一份重放时照核心的轮号定 key（[Transcript.coreKeys]），回答以前别先交出去（[Chat.holdReplay]）。 */
internal fun Engine.beforeLoad(chat: Chat, replay: Replay?) {
    chat.transcript.coreKeys = replay != null
    chat.holdReplay = replay != null
    chat.paging = null
}

/**
 * 载入的回答到了、重放都并进来了（调之前 [AcpClient.caughtUp]）：记下游标；行太少（不满一屏的量，[MIN_ROWS]）而更早的还有的，当场再往前取，
 * 补够了才算载入完、交给页面（不然先画一小段，再在上面接一段，短内容靠上的那几行会被挤下去）。整份载入的什么都不做。
 * [old] 是原地重新载入（[reloadInPlace]）时原来那一份：先把它手里比这次回来的更早的行接过来（[keepOlder]）。
 */
internal suspend fun Engine.afterLoad(c: AcpClient, chat: Chat, opened: OpenedSession, old: Chat? = null) {
    chat.transcript.tag = null
    val h = opened.history
    if (h == null) {
        chat.transcript.coreKeys = false
        releaseReplay(chat)
        return
    }
    val p = Paging(h.before, h.more, chat.transcript.tagged)
    chat.paging = p
    old?.let { keepOlder(it, chat) }
    val id = chat.id
    while (id != null && p.more && chat.transcript.rows() < MIN_ROWS && chat.paging === p) {
        if (!fetchPage(c, chat, id, p)) break
    }
    releaseReplay(chat)
    if (p.stale && id != null) scope.launch { reloadPaged(c, chat, id) }
}

/** 分段载入的回答等补够了才放（[afterLoad]）：这时才算重放完、交给页面。 */
private fun Engine.releaseReplay(chat: Chat) {
    if (!chat.holdReplay) return
    chat.holdReplay = false
    chat.session = chat.session.copy(replaying = false)
    showOlder(chat)
    if (chat === view) throttle.flushNow()
}

/** 往上翻快到头了（页面调）：正在看的会话还有更早的、没在取，就取一段接在前面。 */
fun Engine.loadOlder() {
    scope.launch {
        val c = client ?: return@launch
        val chat = view
        val p = chat.paging ?: return@launch
        val id = chat.id ?: return@launch
        if (p.loading || !p.more || chat.session.replaying || chat.session.reverting) return@launch
        fetchPage(c, chat, id, p)
    }
}

/**
 * 取 [p] 前面的一段、接在 [chat] 的最前面；成了交回 true。游标失效的（撤回、压缩、清空过）原地重新载入（[reloadPaged]）；别的错记下核心的话，
 * 页面顶上那一行写出来，人往上拉再试（[Paging.failed]）。
 */
private suspend fun Engine.fetchPage(c: AcpClient, chat: Chat, id: String, p: Paging): Boolean {
    val before = p.before ?: return false.also { p.more = false }
    p.loading = true
    p.failed = null
    showOlder(chat)
    // 顶上那一行「正在载入更早的消息…」现在就画出来（取的这一会儿看得到）
    if (chat === view && !chat.session.replaying) publish()
    var ok = false
    try {
        val skip = p.skipFrom
        var page = c.history.before(id, before, if (skip == null) PAGE_TURNS else REFILL_TURNS, if (skip == null) PAGE_BYTES else REFILL_BYTES)
        if (chat.paging !== p) return false
        var take = page.updates
        if (skip != null) {
            // 接过来的那几轮手里已经有：跳过去，一段一段往前取到比它们早的（每段取完就丢，不攒）
            while (true) {
                take = olderThan(page.updates, skip)
                if (take.isNotEmpty() || !page.more || page.before == null) break
                page = c.history.before(id, page.before, REFILL_TURNS, REFILL_BYTES)
                if (chat.paging !== p) return false
            }
            p.skipFrom = null
        }
        prependPage(chat, take)
        p.before = page.before
        p.more = page.more && page.before != null
        p.turns += take.turns()
        ok = true
    } catch (e: RpcException) {
        if (e.staleCursor) {
            p.loading = false
            // 载入时补段：还在重放（[Chat.holdReplay]），放开以后再重新载入（[afterLoad]）
            if (chat.holdReplay) p.stale = true else reloadPaged(c, chat, id)
            return false
        }
        p.failed = e.message.orEmpty().ifEmpty { "${e.code}" }
        log("history failed: ${e.code}")
    } catch (e: java.io.IOException) {
        p.failed = e.message ?: e.javaClass.simpleName
    } catch (e: io.github.miyu_agent.litemiyu.acp.UnexpectedResponseException) {
        p.failed = e.message ?: e.javaClass.simpleName
    } finally {
        p.loading = false
    }
    showOlder(chat)
    if (chat === view && !chat.session.replaying) publish()
    return ok
}

/**
 * 游标失效（撤回、恢复、压缩、清空过，docs/01 第三十六节第六条）：照最新的重新载入，原地换上（[reloadInPlace]）。要的轮数是手里的加一段：
 * 看着的那几行还在，key 照核心的轮号（同一轮同一个 key），列表照 key 留着位置，人接着往上翻就接着取。
 */
internal suspend fun Engine.reloadPaged(c: AcpClient, chat: Chat, id: String) {
    if (chat.session.running || chat.session.reverting || chat.session.replaying) return
    val turns = (chat.paging?.turns ?: 0) + PAGE_TURNS
    log("history: stale cursor, reloading $turns turns in place")
    reloadInPlace(c, chat, id, keep = true, turns = turns)
}

/**
 * 原地重新载入（[reloadInPlace]）时：核心一次最多给 [MAX_TURNS] 轮（协调人审帮手一百三十九的代码看到的：人往上翻接上了比这还多的，
 * 重新载入回来的只有最近的那些，最上面的行没了，人正看着那里的话位置会跳；手里的轮数 [Paging.turns] 也是估的，可能比实际少）。原来那一份
 * [old] 手里比这次回来的最早一轮还早的行原样接过来（行是不变的，同一个对象，不多占内存；key 照核心的轮号，列表照 key 留着位置）：
 * 游标失效的那几件事（撤回、恢复、压缩、清空）只动最近的几轮，这么早的不变。原来那一份已经接到头的，这一份也到头；没到头的记下
 * [Paging.skipFrom]，再往上翻时跳过手里已经有的。帮手一百四十一先试过照旧往前一段段取回来，3000 轮时新旧两份同时在内存里，模拟器上应用
 * 内存不够没了，改成这样。
 */
internal fun Engine.keepOlder(old: Chat, fresh: Chat) {
    val p = fresh.paging ?: return
    val first = fresh.transcript.firstTag ?: return
    if (!p.more) return
    val rows = rowsBefore(old.transcript.snapshot(), first)
    if (rows.isEmpty()) return
    fresh.transcript.prepend(rows)
    val turns = rows.mapNotNull { keyTurn(it.key) }.filter { it >= 0 }.distinct().size
    p.turns += turns
    fresh.transcript.firstTag = old.transcript.firstTag
    val op = old.paging
    if (op == null || !op.more) {
        p.more = false
        p.before = null
    } else {
        p.skipFrom = old.transcript.firstTag
    }
    log("history: kept $turns older turns from before the reload")
}

/** 行的 key 里的轮号（「u12」「t12.0」「f12」「n-5.1」：一个小写字母接轮号；一段开头、第一轮以前的行是负的），读不出的 null。 */
internal fun keyTurn(key: String): Long? = KEY_TURN.find(key)?.groupValues?.get(1)?.toLongOrNull()

private val KEY_TURN = Regex("^[a-z](-?\\d+)")

/** [rows]（照先后）开头那一截在第 [first] 轮以前的行：轮号比它小的，和一段开头那几行（负的轮号，绝对值比它小）。读不出轮号的就停。 */
internal fun rowsBefore(rows: List<ChatItem>, first: Long): List<ChatItem> {
    val n = rows.indexOfFirst { r -> keyTurn(r.key).let { it == null || kotlin.math.abs(it) >= first } }
    return if (n < 0) rows else rows.subList(0, n)
}

/** 一段（照先后）里第 [skip] 轮以前的那一截（[keepOlder] 接过来的那些轮跳过去）。 */
internal fun olderThan(updates: List<SessionUpdate>, skip: Long): List<SessionUpdate> {
    val cut = updates.indexOfFirst { (it.turnTag() ?: 0) >= skip }
    return if (cut < 0) updates else updates.subList(0, cut)
}

/** 一段里有几轮（带的轮号有几个不同的）。 */
internal fun List<SessionUpdate>.turns(): Int {
    var n = 0
    var last: Long? = null
    for (u in this) {
        val t = u.turnTag() ?: continue
        if (t != last) {
            n++
            last = t
        }
    }
    return n
}

/** 一段（[updates]，照先后）重放成行接在 [chat] 的最前面。 */
internal fun Engine.prependPage(chat: Chat, updates: List<SessionUpdate>) {
    val rows = replayPage(updates, replayMarks, wallClock)
    if (rows.isNotEmpty()) chat.transcript.prepend(rows)
    updates.firstNotNullOfOrNull { it.turnTag() }?.let { chat.transcript.firstTag = it }
}

/**
 * 一段（[updates]，照先后，每一条带轮号）重放成行：一份新的 [Transcript]，照核心的轮号定 key（[Transcript.startPage]），只要正文的行；会话本身的
 * 变化（用量、标题、配置项）不要（载入时核心已经照整份给了）。最后一轮在这一段里是完整的，收尾（回答、时间线照做完的画）。纯函数，测试用。
 */
internal fun replayPage(updates: List<SessionUpdate>, marks: Boolean, clock: () -> Long): List<ChatItem> {
    val t = Transcript(clock)
    replayInto(t, updates, marks, clock)
    if (t.firstTag == null) return emptyList()
    t.closeLive()
    return t.snapshot()
}

/** 一段接着重放进 [t]（连着的几段一段段放进同一份；头一段照它第一条带的轮号定开头的 key，[Transcript.startPage]）。 */
internal fun replayInto(t: Transcript, updates: List<SessionUpdate>, marks: Boolean, clock: () -> Long) {
    if (t.firstTag == null) updates.firstNotNullOfOrNull { it.turnTag() }?.let(t::startPage)
    for (u in updates) {
        u.turnTag()?.let { t.tag = it }
        Updates.apply(u, t, marks, {}, clock)
    }
}

/** 正在看的会话里人说过的每一句（跳转消息的列表，核心列的，旧的在前）；不是分段载入的、取不成的是 null（页面照手里的行列）。 */
suspend fun Engine.spoken(): List<io.github.miyu_agent.litemiyu.acp.SpokenLine>? = withContext(dispatcher) {
    val c = client ?: return@withContext null
    val chat = view
    val id = chat.id ?: return@withContext null
    if (chat.paging == null || chat.session.agent != null) return@withContext null
    try {
        c.history.spoken(id)
    } catch (e: Exception) {
        log("spoken failed: $e")
        null
    }
}

/**
 * 跳转到人说过的 [line] 那一句（docs/02 第三十一节）：已经载入的交回它那一行的 key；还没载入的照它的游标往后一段段取，取到已经载入的那一段
 * （轮号碰到手里最早的一轮）为止，接在前面（窗口一直连着到最新，不留缺口），再交回 key。取不成交回 null（[Paging.failed] 写原因）。
 * 中途游标失效的原地重新载入、照轮号再找一次那一句的游标（[spoken]）再取一次。调的协程被取消就停（已经取到的不接上）。
 */
suspend fun Engine.reach(line: io.github.miyu_agent.litemiyu.acp.SpokenLine): String? = withContext(dispatcher) { reachIn(view, line) }

private suspend fun Engine.reachIn(chat: Chat, line: io.github.miyu_agent.litemiyu.acp.SpokenLine): String? {
    keyOfTurn(chat, line.turn)?.let { return it }
    val c = client ?: return null
    val id = chat.id ?: return null
    var cursor = line.cursor
    var tries = 0
    while (true) {
        val p = chat.paging ?: return null
        val stop = chat.transcript.firstTag
        if (stop == null || line.turn >= stop) return nearestKey(chat, line.turn)
        try {
            // 一段到了就重放进同一份（这几段连着），不攒着整段整段的报文：取很远的一句时一次几兆，攒到最后再放，3000 轮要攒上百兆（模拟器上 OOM）
            val t = Transcript(wallClock)
            var first: io.github.miyu_agent.litemiyu.acp.HistoryPage? = null
            var turns = 0
            var from: String? = cursor
            while (from != null) {
                val page = c.history.from(id, from, REACH_TURNS, REACH_BYTES)
                if (chat.paging !== p) return null
                if (first == null) first = page
                val cut = page.updates.indexOfFirst { (it.turnTag() ?: 0) >= stop }
                val take = if (cut >= 0) page.updates.subList(0, cut) else page.updates
                replayInto(t, take, replayMarks, wallClock)
                turns += take.turns()
                if (cut >= 0) break
                from = page.after.takeIf { page.moreAfter }
            }
            val head = first ?: return null
            t.closeLive()
            val rows = t.snapshot()
            if (rows.isNotEmpty()) chat.transcript.prepend(rows)
            t.firstTag?.let { chat.transcript.firstTag = it }
            p.before = head.before
            p.more = head.more && head.before != null
            p.turns += turns
            showOlder(chat)
            if (chat === view) publish()
            return nearestKey(chat, line.turn)
        } catch (e: RpcException) {
            if (!e.staleCursor || tries++ > 0) {
                log("reach failed: ${e.code}")
                return null
            }
            reloadPaged(c, chat, id)
            val now = view.takeIf { it.id == id } ?: return null
            if (now !== chat) return reachIn(now, line)
            cursor = runCatching { c.history.spoken(id) }.getOrNull()?.firstOrNull { it.turn == line.turn }?.cursor ?: return null
        } catch (e: java.io.IOException) {
            log("reach failed: $e")
            return null
        }
    }
}

/** 第 [turn] 轮（核心的轮号）里你说的那一句的 key；手里没有交回 null。 */
internal fun keyOfTurn(chat: Chat, turn: Long): String? =
    chat.transcript.snapshot().firstOrNull { it is ChatItem.User && it.turn == turn }?.key

/** 同 [keyOfTurn]；那一轮没有你说的那一句（只有附件、核心开的一轮画法不同）的取那一轮以后最早的一句。 */
private fun nearestKey(chat: Chat, turn: Long): String? {
    val users = chat.transcript.snapshot().filterIsInstance<ChatItem.User>()
    return (users.firstOrNull { it.turn == turn } ?: users.firstOrNull { (it.turn ?: Long.MAX_VALUE) >= turn })?.key
}

/**
 * 离开分段载入的会话（切走、开新会话）时：人往上翻了很多（手里的行超过 [TRIM_ROWS]）、它闲着（没在跑、没在撤回、没有排着的话、在等人回答的、
 * 后台任务、循环，没在编辑、没有「已撤回 · 恢复」那一行）的，放掉手里的行，下次切回来照最近一段重新载入（[Chat.reload]），从最底下看起
 * （[Chat.trims] 加一，页面换一份新的列表位置）。内存里留的会话个数照旧（[Engine.KEEP]）：留下的每一份最多是这么多行加一轮在跑的。
 */
internal fun Engine.trimAway(chat: Chat) {
    if (chat.paging == null || chat.transcript.rows() <= TRIM_ROWS) return
    val id = chat.id ?: return
    val s = chat.session
    if (s.running || s.replaying || s.reverting || s.editing != null || s.restorable != null || s.loop != null || s.agent != null) return
    if (chat.jobs.running > 0 || !queues.of(id).isEmpty || replies.waiting(id)) return
    chat.transcript.clear()
    chat.paging = null
    chat.reload = true
    chat.trims++
    chat.session = s.copy(older = null, trims = chat.trims)
}

/** 页面顶上那一行（在取、取不成、还有更早的）跟着 [Chat.paging] 换（[OpenSession.older]）。 */
internal fun Engine.showOlder(chat: Chat) {
    val p = chat.paging
    val next = p?.let { Older(it.more, it.loading, it.failed) }
    if (chat.session.older != next) chat.session = chat.session.copy(older = next)
}

/** 分段载入的这一份一共有几行（前面接上的段和最近的一段）。 */
internal fun Transcript.rows(): Int = older.size + items.size

/** 打开时一段要几轮：照最近 20 轮（第一屏放得满、往上滑一点还有内容；docs/02 第三十一节记着量的数）。 */
internal const val PAGE_TURNS = 20

/** 一段最多约多少字节（核心照日志估，至少给一轮）：20 轮的会话日志大约 300 kB，一轮特别大的（长的命令输出）不让一段拖成几兆。 */
internal const val PAGE_BYTES = 1_048_576L

/** 打开时行太少（不满一屏的量）、更早的还有的，当场再往前取，补到这么多行。 */
internal const val MIN_ROWS = 60

/** 原地重新载入（游标失效、恢复撤回、核心重起）时一段最多多大：手里有多少都要回来，实际上不设限。 */
internal const val RELOAD_BYTES = 1L shl 40

/** 跳转时往后一次取几轮、最多多大（很远的一句要取好几段）。 */
private const val REACH_TURNS = 200
private const val REACH_BYTES = 4_194_304L

/** 跳过接过来的那几轮往前取（[Paging.skipFrom]）时一段取几轮、最多多大：同跳转，一段取完就丢，不攒几十兆的报文。 */
internal const val REFILL_TURNS = REACH_TURNS
internal const val REFILL_BYTES = REACH_BYTES

/** 离开时手里的行超过这么多的放掉（[trimAway]）：约 170 轮、Java 堆约 6 MB（docs/02 第三十一节记着量的数）。 */
internal const val TRIM_ROWS = 2000

/** 核心一次最多给几轮（`turns` 大过它的按它给）。 */
internal const val MAX_TURNS = 1000
