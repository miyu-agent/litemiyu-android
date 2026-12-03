package io.github.miyu_agent.litemiyu.acp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import kotlin.concurrent.thread

/**
 * 几个会话同时用，对着设备上的真核心核实（默认不跑，同 [RealCoreTest]；假模型是 tools/fake-model-scenes.py，听 acp-real-core.sh 的端口）：
 * 1. 甲在跑（SCENE-SLOW）时开乙并发一句：两边的字交替到；
 * 2. 甲在跑时 session/load 一个旧会话丙：照常重放、回答；
 * 3. 开到第 9 个醒着的会话以后，最早的那个闲着的再发话：照常答（核心照日志叫醒它）；
 * 4. 甲在等人回答（SCENE-ASKLATE 的提问）时去用乙，乙做完一轮回来甲的提问还在、答了照常接着跑；
 * 5. 取消甲不影响乙。
 * 每一步打印看到的，测试只钉不出意外的那几条；收发的原文记进 LITEMIYU_TRANSCRIPT。
 */
class RealCoreMultiTest {
    @Before
    fun onlyWhenAsked() = assumeTrue("set LITEMIYU_REAL_CORE=1 to run against a real core", RealCore.enabled)

    private class Seen(val at: Long, val event: AcpEvent)

    @Test
    fun severalSessionsAtOnce() = runBlocking(Dispatchers.Default) {
        withTimeout(600_000) { supervisorScope { walk() } }
    }

    private suspend fun CoroutineScope.walk() {
        RealCore("multi").use { core ->
            val cwd = "${core.dir}/work"
            val c = core.client
            c.initialize(Implementation("litemiyu-android-test", "多会话核实🙂", "0.0.1"))
            val t0 = System.currentTimeMillis()
            val all = Collections.synchronizedList(mutableListOf<Seen>())
            val pump = thread(isDaemon = true, name = "pump") {
                while (true) {
                    val e = try {
                        core.event(600)
                    } catch (_: Throwable) {
                        break
                    }
                    all += Seen(System.currentTimeMillis() - t0, e)
                    if (e is AcpEvent.Disconnected) break
                }
            }
            fun chunks(sid: String) = synchronized(all) {
                all.filter { (it.event as? AcpEvent.Update)?.let { u -> u.sessionId == sid && u.update is SessionUpdate.AgentMessageChunk } == true }
            }
            fun waitFor(what: String, seconds: Int = 90, ok: () -> Boolean) {
                repeat(seconds * 10) {
                    if (ok()) return
                    Thread.sleep(100)
                }
                throw AssertionError("timed out: $what")
            }

            // 先有一个旧会话丙：说一句就完。
            val sidC = c.newSession(cwd).sessionId
            assertEquals(StopReason.END_TURN, c.prompt(sidC, listOf(ContentBlock.Text("你好🙂 这是旧会话丙"))))
            println("[1] old session C=$sidC done one turn")

            // 1. 甲在跑时开乙并发一句。
            val sidA = c.newSession(cwd).sessionId
            val turnA = async { runCatching { c.prompt(sidA, listOf(ContentBlock.Text("SCENE-SLOW 甲慢慢说"))) } }
            waitFor("A streaming") { chunks(sidA).size >= 3 }
            val sidB = c.newSession(cwd).sessionId
            val turnB = async { runCatching { c.prompt(sidB, listOf(ContentBlock.Text("SCENE-SLOW 乙也慢慢说📦"))) } }
            waitFor("B streaming") { chunks(sidB).size >= 6 }
            val a = chunks(sidA).map { it.at }
            val b = chunks(sidB).map { it.at }
            val bStart = b.first()
            val aDuringB = a.count { it > bStart }
            println("[1] A=$sidA B=$sidB: A chunks=${a.size} (of which after B started: $aDuringB), B chunks=${b.size}; B first at ${bStart}ms")
            assertTrue("A keeps streaming while B runs", aDuringB >= 3)

            // 2. 甲、乙都在跑时载入旧会话丙。
            val loadAt = System.currentTimeMillis() - t0
            val loaded = runCatching { c.loadSession(sidC, cwd) }
            val replayed = synchronized(all) { all.count { it.at >= loadAt && (it.event as? AcpEvent.Update)?.sessionId == sidC } }
            println("[2] load C while A, B run: ${loaded.exceptionOrNull() ?: "ok"}; C updates replayed=$replayed; A chunks now=${chunks(sidA).size}")
            assertTrue(loaded.isSuccess)

            // 5. 取消甲，乙照常。
            val beforeCancelB = chunks(sidB).size
            c.cancel(sidA)
            val stopA = turnA.await()
            val afterCancelAt = System.currentTimeMillis() - t0
            waitFor("B keeps going after A cancelled") { chunks(sidB).count { it.at > afterCancelAt } >= 3 }
            println("[5] cancel A -> A stop=${stopA.getOrNull() ?: stopA.exceptionOrNull()}; B chunks before=$beforeCancelB now=${chunks(sidB).size}")
            assertEquals(StopReason.CANCELLED, stopA.getOrNull())
            c.cancel(sidB)
            println("[5] cancel B -> ${turnB.await().getOrNull()}")

            // 再在一个跑着的会话上 load 一次：核心说什么。
            val turnA2 = async { runCatching { c.prompt(sidA, listOf(ContentBlock.Text("SCENE-SLOW 甲再来"))) } }
            waitFor("A streaming again") { chunks(sidA).size >= beforeCancelB + 2 }
            val busyLoad = runCatching { c.loadSession(sidA, cwd) }
            println("[2b] load A while A runs: ${busyLoad.exceptionOrNull()?.let { (it as? RpcException)?.let { e -> "${e.code} ${e.message}" } ?: it.toString() } ?: "ok"}")
            val secondPrompt = runCatching { c.prompt(sidA, listOf(ContentBlock.Text("第二句"))) }
            println("[2c] prompt A while A runs: ${secondPrompt.exceptionOrNull()?.let { (it as? RpcException)?.let { e -> "${e.code} ${e.message}" } ?: it.toString() } ?: secondPrompt.getOrNull()}")
            c.cancel(sidA)
            println("[2c] cancel A -> ${turnA2.await().getOrNull()}")

            // 4. 甲在等提问时去用乙。
            val askA = async { runCatching { c.prompt(sidA, listOf(ContentBlock.Text("SCENE-ASKLATE 甲问问题"))) } }
            waitFor("A asks", 60) { synchronized(all) { all.any { it.event is ElicitationRequest } } }
            val form = synchronized(all) { all.first { it.event is ElicitationRequest }.event as ElicitationRequest }
            println("[4] A asked: sessionId=${form.sessionId} toolCallId=${form.toolCallId} fields=${form.fields.map { it.name }}")
            assertEquals(sidA, form.sessionId)
            assertEquals(StopReason.END_TURN, c.prompt(sidB, listOf(ContentBlock.Text("乙这时候说一句🙂"))))
            val withdrawn = synchronized(all) { all.any { it.event is AcpEvent.RequestWithdrawn } }
            println("[4] B did a whole turn while A waits; A's question withdrawn meanwhile: $withdrawn")
            assertTrue(form.accept(mapOf("q1" to "绿", "q2" to listOf("日志"), "q3" to "xiaomi")))
            println("[4] answered A -> ${askA.await().getOrNull()}")

            // 3. 开到第 9 个以上醒着的会话：最早那个闲着的（丙）再发话。
            val more = (1..8).map { c.newSession(cwd).sessionId }
            for (s in more) c.prompt(s, listOf(ContentBlock.Text("会话 $s 说一句")))
            println("[3] opened ${more.size} more sessions (A, B, C + ${more.size} on this connection)")
            val beforeC = System.currentTimeMillis() - t0
            val again = runCatching { c.prompt(sidC, listOf(ContentBlock.Text("丙歇过以后再说一句"))) }
            val cAfter = synchronized(all) { all.count { it.at >= beforeC && (it.event as? AcpEvent.Update)?.sessionId == sidC } }
            println("[3] prompt C after it should have rested: ${again.getOrNull() ?: again.exceptionOrNull()}; C updates=$cAfter; stderr tail=${core.stderr.takeLast(5)}")
            assertEquals(StopReason.END_TURN, again.getOrNull())

            for (s in listOf(sidA, sidB, sidC) + more) runCatching { c.deleteSession(s) }.exceptionOrNull()?.let { println("cleanup $s: $it") }
            println("client log: ${core.logs}")
            pump.interrupt()
        }
    }
}
