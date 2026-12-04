package io.github.miyu_agent.litemiyu.acp

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * 接在任意一对字节流上的 [LineTransport]：从 [input] 读行，往 [output] 写行。测试里接管道，对着真核心的测试接
 * `adb shell` 子进程的标准输入输出。[close] 关掉两个流，再调 [onClose]（比如结束子进程）。
 */
class StreamTransport(
    private val input: InputStream,
    output: OutputStream,
    maxLineBytes: Int = LineReader.DEFAULT_MAX_LINE_BYTES,
    private val onClose: () -> Unit = {},
) : LineTransport {
    private val reader = LineReader(input, maxLineBytes)
    private val out = output.buffered(WRITE_BUFFER)
    private val writeLock = Any()

    override fun readLine(): String? = reader.readLine()

    override fun writeLine(line: String) {
        require('\n' !in line) { "a message must fit on one line" }
        val bytes = line.toByteArray(Charsets.UTF_8)
        synchronized(writeLock) {
            out.write(bytes)
            out.write('\n'.code)
            out.flush()
        }
    }

    override fun writeLineWith(body: (java.io.Writer) -> Unit) {
        synchronized(writeLock) {
            // 不关这个 Writer（会连着关掉底下的流）：写完刷到 [out]，再写换行
            val w = java.io.OutputStreamWriter(out, Charsets.UTF_8)
            body(w)
            w.flush()
            out.write('\n'.code)
            out.flush()
        }
    }

    /** 先关写的一头（对方读到头可以自己收尾），再关读的一头。不拿写锁：另一条线程卡在写上时也关得掉。 */
    override fun close() {
        try {
            out.close()
        } catch (_: IOException) {
            // 对方已经关了，接着关读的一头。
        }
        try {
            input.close()
        } catch (_: IOException) {
            // 同上。
        }
        onClose()
    }

    private companion object {
        const val WRITE_BUFFER = 16 * 1024
    }
}
