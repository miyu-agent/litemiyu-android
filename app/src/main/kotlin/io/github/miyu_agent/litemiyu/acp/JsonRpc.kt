package io.github.miyu_agent.litemiyu.acp

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.CoroutineContext

/**
 * JSON-RPC 2.0 的一条连接，跑在一个 [LineTransport] 上，一行一条消息。
 *
 * - 读：[start] 起一条读线程，读一行、解析、分发，永远不等上层：回答交给在等的 [request]；对方的请求、通知交给 [Handler]
 *   （在读线程上调，[Handler] 不能阻塞）。坏行（不是 JSON、不是对象、不像请求也不像回答、太长）记一笔跳过。
 * - 写：[request]、[notify]、[IncomingRequest.respond] 在 [io] 上写（管道满了等在那里，不卡调用的线程），一把锁保证两行不搅。
 * - 编号：我们发的请求用从 1 起的整数。回答按编号对上，乱序无妨；同一个编号回两次的，第二次记一笔丢掉。
 * - 取消：等回答的协程被取消时，从表里拿掉这一项，并发 `$/cancel_request`；之后才到的回答当作对不上编号丢掉。
 * - 断开：读到头、读出错、[close] 以后，在等的请求都以 [ConnectionClosedException] 结束，之后的请求立刻失败，最后调
 *   [Handler.onClosed]（只调一次）。
 */
class JsonRpc(
    private val transport: LineTransport,
    private val handler: Handler,
    private val log: (String) -> Unit = {},
    private val io: CoroutineContext = Dispatchers.IO,
) {
    /** 读线程上收到的东西。三个方法都在读线程上调，不能阻塞：放进队列就返回。 */
    interface Handler {
        fun onNotification(method: String, params: Any?)
        fun onRequest(request: IncomingRequest)
        fun onClosed(cause: Throwable?)
    }

    private class Pending(val method: String, val onArrival: ((Result<Any?>) -> Unit)?) {
        val answer = CompletableDeferred<Any?>()
    }

    private val nextId = AtomicLong(0)
    private val pending = ConcurrentHashMap<Long, Pending>()
    private val incoming = ConcurrentHashMap<Any, IncomingRequest>()
    private val writeLock = Any()
    private val started = AtomicBoolean(false)
    private val finished = AtomicBoolean(false)

    @Volatile
    private var closed: ConnectionClosedException? = null

    /** 断开了没有。 */
    val isClosed: Boolean get() = closed != null

    /** 起读线程。只能调一次。 */
    fun start() {
        check(started.compareAndSet(false, true)) { "already started" }
        val reader = Thread({ readLoop() }, "acp-reader")
        reader.isDaemon = true
        reader.start()
    }

    /**
     * 发请求，挂起到回答到了。成功交回 `result` 原样（JSONObject、JSONArray、字符串、数字、布尔，`null` 是 null）；
     * 对方回错误抛 [RpcException]；连接断了抛 [ConnectionClosedException]。
     *
     * [onArrival] 在读线程上、回答一到就调（早于这个函数返回），用来在事件流里按到达的先后放一个标记。它不能阻塞。
     */
    suspend fun request(method: String, params: Any?, onArrival: ((Result<Any?>) -> Unit)? = null): Any? =
        call(method, onArrival) { id ->
            val message = JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method)
            if (params != null) message.put("params", params)
            write(message)
        }

    /**
     * 同 [request]，但 `params` 那一格由 [params] 边拼边写进这一行（写一个完整的 JSON 值）：大图的 base64 一段一段写，不在内存里
     * 拼整行（docs/02 第二十五节）。写的这一段时间里别的消息排在后面（同一把写锁），不会搅进这一行。
     */
    suspend fun requestStreamed(method: String, params: (java.io.Writer) -> Unit, onArrival: ((Result<Any?>) -> Unit)? = null): Any? =
        call(method, onArrival) { id ->
            val head = JSONObject().put("jsonrpc", "2.0").put("id", id).put("method", method).toString().removeSuffix("}")
            withContext(io) {
                synchronized(writeLock) {
                    transport.writeLineWith { w ->
                        w.write(head)
                        w.write(",\"params\":")
                        params(w)
                        w.write("}")
                    }
                }
            }
        }

    private suspend fun call(method: String, onArrival: ((Result<Any?>) -> Unit)?, send: suspend (Long) -> Unit): Any? {
        closed?.let { throw ConnectionClosedException("connection closed; $method not sent", it) }
        val id = nextId.incrementAndGet()
        val waiting = Pending(method, onArrival)
        pending[id] = waiting
        // 断开时先设 closed 再清表：这里放进表以后再看一眼，两种先后都不会漏。
        closed?.let {
            pending.remove(id)
            throw ConnectionClosedException("connection closed; $method not sent", it)
        }
        try {
            // 写这一行不能被取消打断：写出去以后才看到取消的话，下面 await 那里照常发 $/cancel_request；要是在这里就抛出
            // 取消，对方已经收到请求，却收不到取消。
            withContext(NonCancellable) { send(id) }
        } catch (e: IOException) {
            pending.remove(id)
            throw ConnectionClosedException("connection closed while sending $method", e)
        }
        try {
            return waiting.answer.await()
        } catch (e: CancellationException) {
            if (pending.remove(id) != null && closed == null) {
                withContext(NonCancellable) {
                    try {
                        notify(CANCEL_REQUEST, JSONObject().put("requestId", id))
                    } catch (_: IOException) {
                        // 连接已经断了，没有可取消的了。
                    }
                }
            }
            throw e
        }
    }

    /** 发一条通知。连接断了抛 [ConnectionClosedException]。 */
    suspend fun notify(method: String, params: Any?) {
        closed?.let { throw ConnectionClosedException("connection closed; $method not sent", it) }
        val message = JSONObject().put("jsonrpc", "2.0").put("method", method)
        if (params != null) message.put("params", params)
        try {
            write(message)
        } catch (e: IOException) {
            throw ConnectionClosedException("connection closed while sending $method", e)
        }
    }

    /** 关掉传输层。读线程随后读到头，照「断开」收尾。 */
    fun close() {
        transport.close()
    }

    internal suspend fun write(message: JSONObject) {
        val text = message.toString()
        withContext(io) {
            synchronized(writeLock) { transport.writeLine(text) }
        }
    }

    internal fun answered(request: IncomingRequest) {
        incoming.remove(idKey(request.id) ?: return, request)
    }

    private fun readLoop() {
        var cause: Throwable? = null
        try {
            while (true) {
                val line = try {
                    transport.readLine()
                } catch (e: LineTooLongException) {
                    log("dropped a line: ${e.message}")
                    continue
                } ?: break
                if (line.isBlank()) continue
                try {
                    dispatch(line)
                } catch (e: StackOverflowError) {
                    log("dropped a line nested too deeply to parse (${line.length} chars)")
                } catch (e: RuntimeException) {
                    log("handling a message failed: $e")
                }
            }
        } catch (e: IOException) {
            cause = e
        } finally {
            finish(cause)
        }
    }

    private fun dispatch(line: String) {
        val message = parse(line) ?: return
        val method = message.opt("method")
        val id = message.opt("id")
        when {
            method is String && message.has("id") -> onRequest(id, method, message.raw("params"))
            method is String -> onNotification(method, message.raw("params"))
            method == null && message.has("id") && (message.has("result") || message.has("error")) ->
                onResponse(id, message)
            else -> log("dropped a message that is neither a request nor a response: ${preview(line)}")
        }
    }

    private fun parse(line: String): JSONObject? {
        val value = try {
            val tokener = JSONTokener(line)
            val v = tokener.nextValue()
            if (tokener.nextClean() != 0.toChar()) {
                log("dropped a line with text after the JSON value: ${preview(line)}")
                return null
            }
            v
        } catch (e: JSONException) {
            log("dropped a line that is not JSON: ${preview(line)}")
            return null
        }
        if (value !is JSONObject) {
            log("dropped a line that is not a JSON object: ${preview(line)}")
            return null
        }
        return value
    }

    private fun onResponse(id: Any?, message: JSONObject) {
        val key = (id as? Number)?.toLong()
        val waiting = key?.let { pending.remove(it) }
        if (waiting == null) {
            val error = message.obj("error")
            log(
                "dropped a response for unknown or finished id ${unwrap(id)}" +
                    (error?.let { " (error ${it.long("code")}: ${it.str("message")})" } ?: ""),
            )
            return
        }
        val error = message.opt("error")
        val result: Result<Any?> = if (error != null && error != JSONObject.NULL) {
            val e = error as? JSONObject
            Result.failure(
                RpcException(
                    code = e?.int("code") ?: RpcException.INTERNAL_ERROR,
                    message = e?.str("message") ?: "malformed error: ${preview(error.toString())}",
                    data = e?.raw("data"),
                ),
            )
        } else {
            Result.success(message.raw("result"))
        }
        try {
            waiting.onArrival?.invoke(result)
        } finally {
            val failure = result.exceptionOrNull()
            if (failure != null) {
                waiting.answer.completeExceptionally(failure)
            } else {
                waiting.answer.complete(result.getOrNull())
            }
        }
    }

    private fun onRequest(id: Any?, method: String, params: Any?) {
        val request = IncomingRequest(unwrap(id) ?: JSONObject.NULL, method, params, this)
        idKey(unwrap(id))?.let { incoming[it] = request }
        handler.onRequest(request)
    }

    private fun onNotification(method: String, params: Any?) {
        if (method == CANCEL_REQUEST) {
            val requestId = (params as? JSONObject)?.raw("requestId")
            idKey(requestId)?.let { incoming.remove(it)?.withdraw() }
        }
        handler.onNotification(method, params)
    }

    private fun finish(cause: Throwable?) {
        if (!finished.compareAndSet(false, true)) return
        val closedBy = ConnectionClosedException(
            if (cause == null) "connection closed" else "connection lost: $cause",
            cause,
        )
        closed = closedBy
        for (id in pending.keys.toList()) {
            val waiting = pending.remove(id) ?: continue
            waiting.answer.completeExceptionally(
                ConnectionClosedException("connection closed while waiting for ${waiting.method}", cause),
            )
        }
        incoming.values.forEach { it.withdraw() }
        incoming.clear()
        handler.onClosed(cause)
    }

    companion object {
        const val CANCEL_REQUEST = "\$/cancel_request"
    }
}
