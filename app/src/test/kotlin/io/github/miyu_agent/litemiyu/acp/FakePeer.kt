package io.github.miyu_agent.litemiyu.acp

import org.json.JSONObject
import org.junit.Assert.assertNotNull
import java.io.IOException
import java.io.OutputStream
import java.nio.channels.Channels
import java.nio.channels.Pipe
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * 测试里的对端：两根操作系统的管道（java.nio.channels.Pipe）接成一对。[transport] 交给被测的客户端；对端这一头照剧本
 * 说话（[send]），收到的每一行由一条线程读进队列（[next]）。管道有缓冲上限，写满了会等，和真的子进程一样。
 */
class FakePeer(maxLineBytes: Int = LineReader.DEFAULT_MAX_LINE_BYTES) : AutoCloseable {
    private val toPeer = Pipe.open()
    private val toClient = Pipe.open()
    private val peerOut: OutputStream = Channels.newOutputStream(toClient.sink())
    private val received = LinkedBlockingQueue<String>()

    /** 客户端用的那一头。 */
    val transport: LineTransport = StreamTransport(
        Channels.newInputStream(toClient.source()),
        Channels.newOutputStream(toPeer.sink()),
        maxLineBytes,
    )

    init {
        val reader = LineReader(Channels.newInputStream(toPeer.source()))
        Thread({
            try {
                while (true) received.put(reader.readLine() ?: break)
            } catch (_: IOException) {
                // 关了。
            }
        }, "fake-peer-reader").apply { isDaemon = true }.start()
    }

    /** 原样写一行（可以是坏行）。 */
    fun send(line: String) {
        synchronized(peerOut) {
            peerOut.write(line.toByteArray(Charsets.UTF_8))
            peerOut.write('\n'.code)
            peerOut.flush()
        }
    }

    fun send(message: JSONObject) = send(message.toString())

    /** 原样写字节（测试切在多字节字符中间的情况）。 */
    fun sendBytes(bytes: ByteArray) {
        synchronized(peerOut) {
            peerOut.write(bytes)
            peerOut.flush()
        }
    }

    /** 回我们的请求 [id]：成功。 */
    fun result(id: Any, result: Any?) =
        send(JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result ?: JSONObject.NULL))

    fun error(id: Any, code: Int, message: String, data: Any? = null) {
        val e = JSONObject().put("code", code).put("message", message)
        if (data != null) e.put("data", data)
        send(JSONObject().put("jsonrpc", "2.0").put("id", id).put("error", e))
    }

    fun notification(method: String, params: Any?) =
        send(JSONObject().put("jsonrpc", "2.0").put("method", method).put("params", params))

    fun request(id: Any, method: String, params: Any?) =
        send(JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).put("params", params))

    /** 客户端发来的下一行，最多等 [seconds] 秒。 */
    fun nextLine(seconds: Long = 5): String {
        val line = received.poll(seconds, TimeUnit.SECONDS)
        assertNotNull("the client sent nothing within $seconds s", line)
        return line!!
    }

    fun next(seconds: Long = 5): JSONObject = JSONObject(nextLine(seconds))

    /** 客户端发来的下一行，[millis] 毫秒内没有的是 null。 */
    fun poll(millis: Long = 200): String? = received.poll(millis, TimeUnit.MILLISECONDS)

    /** 对端这一头关掉写（客户端读到头）。 */
    fun hangUp() {
        synchronized(peerOut) { peerOut.close() }
    }

    override fun close() {
        try {
            peerOut.close()
        } catch (_: IOException) {
        }
        toPeer.source().close()
        transport.close()
    }
}
