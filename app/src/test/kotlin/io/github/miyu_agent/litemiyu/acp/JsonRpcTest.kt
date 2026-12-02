package io.github.miyu_agent.litemiyu.acp

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException as CoroutinesCancellation

class JsonRpcTest {
    private val logs: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val notes = LinkedBlockingQueue<Pair<String, Any?>>()
    private val requests = LinkedBlockingQueue<IncomingRequest>()
    private val closedCalls = LinkedBlockingQueue<String>()

    private fun connect(peer: FakePeer): JsonRpc {
        val rpc = JsonRpc(peer.transport, object : JsonRpc.Handler {
            override fun onNotification(method: String, params: Any?) {
                notes.put(method to params)
            }
            override fun onRequest(request: IncomingRequest) {
                requests.put(request)
            }
            override fun onClosed(cause: Throwable?) {
                closedCalls.put(cause.toString())
            }
        }, log = { logs.add(it) })
        rpc.start()
        return rpc
    }

    private val peers = mutableListOf<FakePeer>()
    private fun peer(max: Int = LineReader.DEFAULT_MAX_LINE_BYTES) = FakePeer(max).also { peers.add(it) }

    @After
    fun tearDown() = peers.forEach { it.close() }

    /** 协程跑在线程池上：对端的 [FakePeer.next] 是阻塞的，不能和被测的协程挤在同一条线程上。 */
    private fun <T> run(block: suspend kotlinx.coroutines.CoroutineScope.() -> T): T =
        runBlocking(kotlinx.coroutines.Dispatchers.Default) {
            // supervisorScope：一个 async 以异常结束（测试正要看这个异常）时不连带取消整个测试。
            withTimeout(30_000) { kotlinx.coroutines.supervisorScope { block() } }
        }

    @Test
    fun requestGetsItsResult() = run {
        val p = peer()
        val rpc = connect(p)
        val answer = async { rpc.request("echo", JSONObject().put("text", "你好🙂")) }
        val sent = p.next()
        assertEquals("2.0", sent.getString("jsonrpc"))
        assertEquals("echo", sent.getString("method"))
        assertEquals("你好🙂", sent.getJSONObject("params").getString("text"))
        p.result(sent.getLong("id"), JSONObject().put("back", "收到✅"))
        assertEquals("收到✅", (answer.await() as JSONObject).getString("back"))
    }

    @Test
    fun outOfOrderResponsesMatchById() = run {
        val p = peer()
        val rpc = connect(p)
        val first = async { rpc.request("a", null) }
        val idA = p.next().getLong("id")
        val second = async { rpc.request("b", null) }
        val idB = p.next().getLong("id")
        p.result(idB, "second")
        p.result(idA, "first")
        assertEquals("first", first.await())
        assertEquals("second", second.await())
    }

    @Test
    fun nullAndScalarResults() = run {
        val p = peer()
        val rpc = connect(p)
        val a = async { rpc.request("n", null) }
        p.result(p.next().getLong("id"), null)
        assertNull(a.await())
        val b = async { rpc.request("arr", null) }
        p.result(p.next().getLong("id"), JSONArray().put(1).put("二"))
        assertEquals("二", (b.await() as JSONArray).getString(1))
    }

    @Test
    fun errorResponseBecomesRpcException() = run {
        val p = peer()
        val rpc = connect(p)
        val a = async { rpc.request("x", null) }
        p.error(p.next().getLong("id"), -32602, "参数不对🙂", JSONObject().put("reason", "bad_id"))
        try {
            a.await()
            fail("expected RpcException")
        } catch (e: RpcException) {
            assertEquals(-32602, e.code)
            assertEquals("参数不对🙂", e.message)
            assertEquals("bad_id", e.dataString("reason"))
        }
    }

    @Test
    fun theSameIdAnsweredTwiceKeepsTheFirstAndLogsTheSecond() = run {
        val p = peer()
        val rpc = connect(p)
        val a = async { rpc.request("x", null) }
        val id = p.next().getLong("id")
        p.result(id, "one")
        p.result(id, "two")
        assertEquals("one", a.await())
        val b = async { rpc.request("y", null) }
        p.result(p.next().getLong("id"), "after")
        assertEquals("after", b.await())
        assertTrue(logs.toString(), logs.any { "unknown or finished id $id" in it })
    }

    @Test
    fun brokenLinesAreLoggedAndSkipped() = run {
        val p = peer()
        val rpc = connect(p)
        val a = async { rpc.request("x", null) }
        val id = p.next().getLong("id")
        p.send("this is not json 中文🙂")
        p.send("[1,2,3]")
        p.send("\"just a string\"")
        p.send("{\"jsonrpc\":\"2.0\"}")
        p.send("{\"id\":1} trailing")
        p.send("{\"unterminated\": \"🙂")
        p.send("")
        p.send("{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":-32700,\"message\":\"Parse error\"}}")
        p.send("[".repeat(100_000))
        p.result(id, "still fine")
        assertEquals("still fine", a.await())
        assertEquals(logs.toString(), 8, logs.size)
        assertTrue(logs.any { "-32700" in it })
    }

    @Test
    fun aMultiMegabyteLineWithChineseAndEmojiArrivesWhole() = run {
        val p = peer()
        val rpc = connect(p)
        val a = async { rpc.request("big", null) }
        val text = "工具输出🙂".repeat(600_000) + "结尾✅"
        p.result(p.next().getLong("id"), JSONObject().put("text", text))
        val got = (a.await() as JSONObject).getString("text")
        assertEquals(text.length, got.length)
        assertTrue(got.endsWith("结尾✅"))
        assertEquals(text, got)
    }

    @Test
    fun aLineOverTheLimitIsDroppedAndTheConnectionGoesOn() = run {
        val p = peer(max = 4096)
        val rpc = connect(p)
        val a = async { rpc.request("x", null) }
        val id = p.next().getLong("id")
        p.result(id, "x".repeat(10_000))
        p.result(id, "short🙂")
        assertEquals("short🙂", a.await())
        assertTrue(logs.toString(), logs.any { "dropped a line" in it && "4096" in it })
    }

    @Test
    fun cancellingTheCallerSendsCancelRequestAndDropsTheLateAnswer() = run {
        val p = peer()
        val rpc = connect(p)
        val a = async { rpc.request("slow", null) }
        val id = p.next().getLong("id")
        a.cancel()
        try {
            a.await()
            fail("expected cancellation")
        } catch (_: CoroutinesCancellation) {
        }
        val cancel = p.next()
        assertEquals("\$/cancel_request", cancel.getString("method"))
        assertEquals(id, cancel.getJSONObject("params").getLong("requestId"))
        assertFalse(cancel.has("id"))
        p.result(id, "too late")
        val b = async { rpc.request("next", null) }
        p.result(p.next().getLong("id"), "ok")
        assertEquals("ok", b.await())
        assertTrue(logs.any { "unknown or finished id $id" in it })
    }

    /**
     * 取消正好落在写请求的那一刻（写还没返回）：请求已经写出去了，照样要发 $/cancel_request。
     * 以前写那一行是可以被取消打断的，打断以后既不等回答、也不发取消，对方白跑一趟（帮手十的设置页测试里偶尔碰到）。
     */
    @Test
    fun cancellingWhileTheRequestIsBeingWrittenStillSendsCancelRequest() = run {
        val p = peer()
        val writing = CountDownLatch(1)
        val release = CountDownLatch(1)
        val slow = object : LineTransport by p.transport {
            private var first = true
            override fun writeLine(line: String) {
                if (first) {
                    first = false
                    p.transport.writeLine(line)
                    writing.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    return
                }
                p.transport.writeLine(line)
            }
        }
        val rpc = JsonRpc(slow, object : JsonRpc.Handler {
            override fun onNotification(method: String, params: Any?) {}
            override fun onRequest(request: IncomingRequest) {}
            override fun onClosed(cause: Throwable?) {}
        }, log = { logs.add(it) })
        rpc.start()
        val a = async { rpc.request("slow", null) }
        val id = p.next().getLong("id")
        assertTrue(writing.await(5, TimeUnit.SECONDS))
        a.cancel()
        release.countDown()
        try {
            a.await()
            fail("expected cancellation")
        } catch (_: CoroutinesCancellation) {
        }
        val cancel = p.next()
        assertEquals("\$/cancel_request", cancel.getString("method"))
        assertEquals(id, cancel.getJSONObject("params").getLong("requestId"))
    }

    @Test
    fun disconnectFailsEveryWaitingRequestAndLaterOnes() = run {
        val p = peer()
        val rpc = connect(p)
        val a = async { rpc.request("a", null) }
        val b = async { rpc.request("b", null) }
        p.next()
        p.next()
        p.hangUp()
        for (d in listOf(a, b)) {
            try {
                d.await()
                fail("expected ConnectionClosedException")
            } catch (e: ConnectionClosedException) {
                assertTrue(e.message!!, "closed" in e.message!!)
            }
        }
        assertEquals("null", closedCalls.poll(5, TimeUnit.SECONDS))
        assertTrue(rpc.isClosed)
        try {
            rpc.request("c", null)
            fail("expected ConnectionClosedException")
        } catch (_: ConnectionClosedException) {
        }
        try {
            rpc.notify("d", null)
            fail("expected ConnectionClosedException")
        } catch (_: ConnectionClosedException) {
        }
        rpc.close()
        assertNull(closedCalls.poll(200, TimeUnit.MILLISECONDS))
    }

    @Test
    fun closingOurSideEndsTheConnection() = run {
        val p = peer()
        val rpc = connect(p)
        val a = async(start = CoroutineStart.UNDISPATCHED) { runCatching { rpc.request("a", null) } }
        p.next()
        rpc.close()
        assertTrue(a.await().exceptionOrNull() is ConnectionClosedException)
        assertTrue(closedCalls.poll(5, TimeUnit.SECONDS) != null)
    }

    @Test
    fun notificationsArriveInOrder() = run {
        val p = peer()
        connect(p)
        for (i in 1..500) p.notification("tick", JSONObject().put("n", i).put("text", "第${i}条🙂"))
        for (i in 1..500) {
            val (method, params) = notes.poll(5, TimeUnit.SECONDS)!!
            assertEquals("tick", method)
            assertEquals(i, (params as JSONObject).getInt("n"))
            assertEquals("第${i}条🙂", params.getString("text"))
        }
    }

    @Test
    fun peerRequestIsAnsweredOnceWithItsOwnId() = run {
        val p = peer()
        connect(p)
        p.request(7, "ask/me", JSONObject().put("q", "要不要？"))
        val r = requests.poll(5, TimeUnit.SECONDS)!!
        assertEquals("ask/me", r.method)
        assertEquals("要不要？", (r.params as JSONObject).getString("q"))
        assertTrue(r.respond(JSONObject().put("a", "要🙂")))
        assertFalse(r.respond(JSONObject().put("a", "again")))
        val back = p.next()
        assertEquals(7, back.getInt("id"))
        assertEquals("要🙂", back.getJSONObject("result").getString("a"))
        assertNull(p.poll())
        p.request("s-1", "ask/str", null)
        val s = requests.poll(5, TimeUnit.SECONDS)!!
        assertTrue(s.fail(-32601, "no such method"))
        val err = p.next()
        assertEquals("s-1", err.getString("id"))
        assertEquals(-32601, err.getJSONObject("error").getInt("code"))
    }

    @Test
    fun peerWithdrawingItsRequestStopsOurAnswer() = run {
        val p = peer()
        connect(p)
        p.request(3, "elicit", null)
        val r = requests.poll(5, TimeUnit.SECONDS)!!
        p.notification("\$/cancel_request", JSONObject().put("requestId", 3))
        val (method, _) = notes.poll(5, TimeUnit.SECONDS)!!
        assertEquals("\$/cancel_request", method)
        assertTrue(r.withdrawn)
        assertFalse(r.respond(null))
        assertNull(p.poll())
    }

    @Test
    fun concurrentWritersNeverInterleave() = run {
        val p = peer()
        val rpc = connect(p)
        val start = CountDownLatch(1)
        val jobs = (1..8).map { w ->
            async(kotlinx.coroutines.Dispatchers.IO) {
                start.await()
                repeat(50) { i -> rpc.notify("w", JSONObject().put("w", w).put("i", i).put("pad", "字🙂".repeat(3000))) }
            }
        }
        start.countDown()
        jobs.forEach { it.await() }
        repeat(400) { JSONObject(p.nextLine()) }
    }
}
