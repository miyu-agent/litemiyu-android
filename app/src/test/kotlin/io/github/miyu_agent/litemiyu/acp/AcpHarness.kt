package io.github.miyu_agent.litemiyu.acp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import java.util.Collections
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** 一个 [AcpClient] 接一个 [FakePeer]；事件由一个协程收进队列，测试照先后取。 */
class AcpHarness(maxLineBytes: Int = LineReader.DEFAULT_MAX_LINE_BYTES) : AutoCloseable {
    val peer = FakePeer(maxLineBytes)
    val logs: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val client = AcpClient(peer.transport, log = { logs.add(it) })
    private val events = LinkedBlockingQueue<AcpEvent>()
    private var collector: Job? = null

    /**
     * 开始收事件（不调的测试自己收）。收的协程不挂在测试的作用域下（不然测试体跑完还要等它），[close] 时取消。
     */
    fun collect() {
        collector = CoroutineScope(Dispatchers.Default).launch { client.events.collect { events.put(it) } }
    }

    fun event(seconds: Long = 5): AcpEvent {
        val e = events.poll(seconds, TimeUnit.SECONDS)
        assertNotNull("no event within $seconds s", e)
        return e!!
    }

    inline fun <reified T : AcpEvent> next(seconds: Long = 5): T {
        val e = event(seconds)
        assertTrue("expected ${T::class.simpleName}, got $e", e is T)
        return e as T
    }

    /** 下一条是 session/update，交回其中的更新。 */
    inline fun <reified T : SessionUpdate> update(sessionId: String = SID): T {
        val e = next<AcpEvent.Update>()
        org.junit.Assert.assertEquals(sessionId, e.sessionId)
        assertTrue("expected ${T::class.simpleName}, got ${e.update}", e.update is T)
        return e.update as T
    }

    fun noEvent(millis: Long = 200) {
        val e = events.poll(millis, TimeUnit.MILLISECONDS)
        assertTrue("unexpected event $e", e == null)
    }

    /** 对端发一条 session/update。 */
    fun sendUpdate(update: JSONObject, sessionId: String = SID) =
        peer.notification("session/update", JSONObject().put("sessionId", sessionId).put("update", update))

    /** 对端等客户端的下一个请求，核对方法名，交回它。 */
    fun expect(method: String): JSONObject {
        val m = peer.next()
        org.junit.Assert.assertEquals(m.toString(), method, m.optString("method"))
        return m
    }

    override fun close() {
        collector?.cancel()
        peer.close()
    }

    companion object {
        const val SID = "01a237b4-5a15-707d-be9a-75e9fbb1a1f7"

        /** 协程跑在线程池上、子协程出错不连带取消、30 秒超时。 */
        fun acpTest(block: suspend CoroutineScope.() -> Unit) =
            runBlocking(Dispatchers.Default) { withTimeout(30_000) { supervisorScope { block() } } }
    }
}

/** 照 JSON 原文造对象（测试里写起来短）。 */
fun json(text: String) = JSONObject(text)
