package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.FakePeer
import io.github.miyu_agent.litemiyu.acp.Implementation
import io.github.miyu_agent.litemiyu.acp.LineTransport
import io.github.miyu_agent.litemiyu.acp.json
import kotlinx.coroutines.asCoroutineDispatcher
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Engine 接假对端：起核心、握手（可以带设置扩展）、开会话。假对端说的话照模拟器上真核心的抄录（[Walk]）。
 * [logs] 收 Engine 写的每一行日志（查密钥没有落进日志）。
 */
class EngineHarness(
    private val settingsVersion: Int? = 1,
    realtime: (() -> Long)? = null,
    foreground: () -> Boolean = { true },
) : AutoCloseable {
    private val peers = LinkedBlockingQueue<FakePeer>()
    private val opened = Collections.synchronizedList(mutableListOf<FakePeer>())
    private val executor = Executors.newSingleThreadExecutor()
    val logs: MutableList<String> = Collections.synchronizedList(mutableListOf<String>())
    /** Engine 交出来要删的图（换会话、清空列表时）。 */
    val discarded: MutableList<String> = Collections.synchronizedList(mutableListOf<String>())
    val engine = Engine(
        launcher = { _ ->
            val p = checkNotNull(peers.poll(5, TimeUnit.SECONDS)) { "no peer queued" }
            opened += p
            Tapped(p.transport) { line -> onWrite?.invoke(line) }
        },
        workDir = { defaultDir },
        resolveDir = { if (it == LINKED) OTHER else it },
        clientInfo = Implementation("litemiyu-android-test", null, "0"),
        dispatcher = executor.asCoroutineDispatcher(),
        log = { logs += it },
        realtime = realtime ?: { System.nanoTime() / 1_000_000 },
        isForeground = foreground,
        discard = { discarded += it },
    )

    /** 新会话默认的工作目录（文件权限给了、收回了，测试里改它）。 */
    @Volatile
    var defaultDir: String = WORK

    /** 握手时 `_meta.litemiyu` 里另外声明的能力号（例如 `rename`、`undo`），在 [open] 以前设。 */
    @Volatile
    var extraCaps: Map<String, Int> = emptyMap()

    /** session/new 的回答另带的 `_meta`（例如预设，docs/01 第十四节），在 [open] 以前设。 */
    @Volatile
    var newSessionMeta: JSONObject? = null

    /** session/new 的回答里的配置项（默认是 [OPTIONS]；没有默认模型时核心给的「未设置模型」那一份，docs/01 第三十四节），在 [open] 以前设。 */
    @Volatile
    var newSessionOptions: JSONArray? = null

    /** 会话列表（核心回 session/list 时用）。 */
    @Volatile
    var sessionList: JSONArray = JSONArray()

    /** 客户端要写的每一行（在写的那条线程上、写出去以前交给它；测试拿它在某一行写出的那一刻做事，例如 [holdEngine]）。 */
    @Volatile
    var onWrite: ((String) -> Unit)? = null

    /**
     * 往 Engine 的那一条线程塞一件卡住的事：它前面排着的照常跑，它后面排进来的都等着，直到交回的那一把放开（最多等 10 秒）。
     * 测试拿它造「Engine 的线程被占着时别的线程已经把事情做完了」的先后（[EngineReplayOrderTest]）。
     */
    fun holdEngine(): CountDownLatch {
        val latch = CountDownLatch(1)
        executor.execute { latch.await(10, TimeUnit.SECONDS) }
        return latch
    }

    /** 下一次起核心时用 [peer]。 */
    fun queue(peer: FakePeer) = peers.put(peer)

    override fun close() {
        engine.close()
        opened.forEach { it.close() }
        executor.shutdownNow()
    }

    fun <T> await(what: String, seconds: Long = 5, read: () -> T, ok: (T) -> Boolean): T {
        val end = System.nanoTime() + seconds * 1_000_000_000
        while (System.nanoTime() < end) {
            val v = read()
            if (ok(v)) return v
            Thread.sleep(10)
        }
        throw AssertionError("timed out waiting for $what; state: ${read()}")
    }

    fun awaitOpen(what: String, ok: (OpenSession) -> Boolean) = await(what, read = { engine.open.value }, ok = ok)
    fun awaitSettings(what: String, ok: (SettingsState) -> Boolean) = await(what, read = { engine.settings.state.value }, ok = ok)

    /** 下一条 [method]；中间夹着的 session/list 照 [sessionList] 回。 */
    fun FakePeer.expect(method: String): JSONObject {
        while (true) {
            val m = next()
            if (m.optString("method") == method) return m
            if (m.optString("method") == "session/list") result(m.get("id"), JSONObject().put("sessions", sessionList))
            else throw AssertionError("expected $method, got $m")
        }
    }

    /** 下一条请求不该是 [method]（等 [millis] 毫秒）；读到的 session/list 照样回。 */
    fun FakePeer.expectNothing(millis: Long = 300) {
        val end = System.currentTimeMillis() + millis
        while (System.currentTimeMillis() < end) {
            val line = poll(50) ?: continue
            val m = JSONObject(line)
            if (m.optString("method") == "session/list") result(m.get("id"), JSONObject().put("sessions", sessionList))
            else throw AssertionError("expected nothing, got $m")
        }
    }

    fun FakePeer.update(update: String, sid: String = SID) =
        notification("session/update", JSONObject().put("sessionId", sid).put("update", JSONObject(update)))

    /** 回一个抄录的回答（结果或者错误）。 */
    fun FakePeer.answer(request: JSONObject, recorded: JSONObject) {
        val id = request.get("id")
        if (recorded.has("error")) {
            val e = recorded.getJSONObject("error")
            error(id, e.getInt("code"), e.getString("message"), e.opt("data"))
        } else {
            result(id, recorded.get("result"))
        }
    }

    /** 起核心、握手；带设置扩展的核心接着回第一次 providers/list（[providers]）。再开会话。交回对端。 */
    fun open(providers: JSONObject = Walk.result("walk", "providers_list-empty")): FakePeer {
        val peer = FakePeer()
        peers.put(peer)
        engine.start()
        val init = peer.expect("initialize")
        val caps = JSONObject().put("loadSession", true)
        val lm = JSONObject()
        if (settingsVersion != null) lm.put("settings", settingsVersion)
        for ((k, v) in extraCaps) lm.put(k, v)
        if (lm.length() > 0) caps.put("_meta", JSONObject().put("litemiyu", lm))
        peer.result(init.get("id"), JSONObject().put("protocolVersion", 1).put("agentCapabilities", caps)
            .put("agentInfo", json("""{"name":"litemiyu","version":"2026.11.2"}""")).put("authMethods", JSONArray()))
        // providers/list 和 session/new 谁先到不一定（都是握手以后马上发的）。
        var opened = false
        var listed = settingsVersion == null
        while (!opened || !listed) {
            val m = peer.next()
            when (m.optString("method")) {
                "session/list" -> peer.result(m.get("id"), JSONObject().put("sessions", sessionList))
                "_litemiyu/providers/list" -> {
                    peer.result(m.get("id"), providers)
                    listed = true
                }
                "session/new" -> {
                    assertEquals(WORK, m.getJSONObject("params").getString("cwd"))
                    val r = JSONObject().put("sessionId", SID).put("configOptions", newSessionOptions ?: OPTIONS)
                    newSessionMeta?.let { r.put("_meta", it) }
                    peer.result(m.get("id"), r)
                    opened = true
                }
                else -> throw AssertionError("unexpected $m")
            }
        }
        awaitOpen("open") { it.status == SessionStatus.Open }
        if (settingsVersion != null) awaitSettings("providers") { it.providers != null }
        return peer
    }

    companion object {
        const val SID = "01a237b4-5a15-707d-be9a-75e9fbb1a1f7"
        const val WORK = "/data/data/pkg/files/work"
        const val OTHER = "/data/data/pkg/files/other"

        /** 人填的、路上有链接的目录：resolveDir 换成 [OTHER]。 */
        const val LINKED = "/data/user/0/pkg/files/other"
        val OPTIONS: JSONArray = JSONArray(
            """[{"id":"model","name":"Model","category":"model","type":"select","currentValue":"custom/m1",
                "options":[{"value":"custom/m1","name":"m1","description":"custom"}]}]""",
        )
    }
}

/** 模拟器上的真核心（3f729aa）走设置扩展抄下的回答（test/resources/acp/settings-walk-emu.jsonl）。 */
object Walk {
    private val records: Map<String, JSONObject> by lazy {
        val text = checkNotNull(Walk::class.java.getResourceAsStream("/acp/settings-walk-emu.jsonl")) { "missing walk" }
            .bufferedReader(Charsets.UTF_8).readText()
        val out = LinkedHashMap<String, JSONObject>()
        for (line in text.lines()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val o = JSONObject(line)
            val key = o.getString("walk") + ":" + o.getString("tag").removePrefix("_litemiyu_")
            out.putIfAbsent(key, o)
        }
        out
    }

    /** 抄录的那一条（有 result 或者 error）。[tag] 是去掉 `_litemiyu_` 的名字，例如 `providers_add-ok`。 */
    fun record(walk: String, tag: String): JSONObject = checkNotNull(records["$walk:$tag"]) { "no record $walk:$tag" }

    fun result(walk: String, tag: String): JSONObject = record(walk, tag).getJSONObject("result")
}

/** 一条测试：起一个 [EngineHarness]，跑完关掉。测试函数要返回 Unit（JUnit 4），所以不直接用 use 的返回值。 */
fun harness(settingsVersion: Int? = 1, body: EngineHarness.(EngineHarness) -> Unit) {
    EngineHarness(settingsVersion).use { it.body(it) }
}

/** 包一层的传输：要写的每一行先交给 [tap]（[EngineHarness.onWrite]），再写出去：对端读到这一行时 [tap] 一定已经做完了。 */
private class Tapped(private val inner: LineTransport, private val tap: (String) -> Unit) : LineTransport {
    override fun readLine(): String? = inner.readLine()

    override fun writeLine(line: String) {
        tap(line)
        inner.writeLine(line)
    }

    override fun close() = inner.close()
}
