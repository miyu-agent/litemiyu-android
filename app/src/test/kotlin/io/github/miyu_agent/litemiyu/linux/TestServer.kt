package io.github.miyu_agent.litemiyu.linux

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Collections

/**
 * 测试里的下载服务器：JDK 自带的 HttpServer，只听本机。路径 → 内容放在 [files]；[ranges] 是 false 时不认 Range（一律回 200 全文）。
 * [requests] 记下每次请求的「路径 Range头」，测试里核对续传。[cutAfter] 不是 null 时每次最多发这么多字节就断开（模拟断网）。
 */
class TestServer : AutoCloseable {
    val files = Collections.synchronizedMap(HashMap<String, ByteArray>())
    @Volatile var ranges = true
    @Volatile var cutAfter: Int? = null
    val requests: MutableList<String> = Collections.synchronizedList(ArrayList())

    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange ->
            try {
                serve(exchange)
            } finally {
                exchange.close()
            }
        }
        start()
    }

    private fun serve(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        val range = exchange.requestHeaders.getFirst("Range")
        requests += "$path ${range ?: "-"}"
        val body = files[path]
        if (body == null) {
            exchange.sendResponseHeaders(404, -1)
            return
        }
        var start = 0
        var code = 200
        if (range != null && ranges) {
            start = range.removePrefix("bytes=").removeSuffix("-").toInt()
            if (start >= body.size) {
                exchange.responseHeaders.add("Content-Range", "bytes */${body.size}")
                exchange.sendResponseHeaders(416, -1)
                return
            }
            code = 206
            exchange.responseHeaders.add("Content-Range", "bytes $start-${body.size - 1}/${body.size}")
        }
        val length = body.size - start
        val send = cutAfter?.coerceAtMost(length) ?: length
        exchange.sendResponseHeaders(code, length.toLong())
        try {
            exchange.responseBody.write(body, start, send)
            exchange.responseBody.flush()
        } catch (_: IOException) {
            // 客户端断开（取消）了
        }
    }

    val base: String get() = "http://127.0.0.1:${server.address.port}"

    override fun close() {
        server.stop(0)
    }
}
