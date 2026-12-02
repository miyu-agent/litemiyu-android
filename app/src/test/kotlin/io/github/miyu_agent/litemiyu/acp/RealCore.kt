package io.github.miyu_agent.litemiyu.acp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import java.io.File
import java.util.Collections
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * 对着设备上的真核心跑：`adb -s <序列号> shell -T '… liblitemiyu.so acp'` 的标准输入输出就是协议。设备上的准备见
 * tools/acp-real-core.sh。环境变量：
 * - `LITEMIYU_REAL_CORE=1` 才跑；
 * - `ANDROID_SERIAL` 设备序列号；
 * - `LITEMIYU_CORE_DIR` 设备上放核心和数据的目录；
 * - `LITEMIYU_TRANSCRIPT`（可省）把收发的每一行记进这个文件（`> ` 是发出去的，`< ` 是收到的）。
 */
class RealCore(private val label: String) : AutoCloseable {
    val dir: String = System.getenv("LITEMIYU_CORE_DIR") ?: error("LITEMIYU_CORE_DIR not set")
    private val serial: String = System.getenv("ANDROID_SERIAL") ?: error("ANDROID_SERIAL not set")
    private val process: Process
    val stderr: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val logs: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val client: AcpClient
    private val events = LinkedBlockingQueue<AcpEvent>()
    private val scope = CoroutineScope(Dispatchers.Default)

    init {
        val command = "cd $dir && HOME=$dir/home LITEMIYU_HOME=$dir/data TMPDIR=$dir/tmp TZ=Asia/Shanghai " +
            "exec ./liblitemiyu.so acp"
        process = ProcessBuilder("adb", "-s", serial, "shell", "-T", command).start()
        thread(isDaemon = true, name = "core-stderr-$label") {
            process.errorStream.bufferedReader(Charsets.UTF_8).forEachLine { stderr.add(it) }
        }
        val base = StreamTransport(process.inputStream, process.outputStream)
        val transport = System.getenv("LITEMIYU_TRANSCRIPT")?.let { Recording(base, File(it), label) } ?: base
        client = AcpClient(transport, log = { logs.add(it) })
        scope.launch { client.events.collect { events.put(it) } }
    }

    /** 下一条事件，最多等 [seconds] 秒。 */
    fun event(seconds: Long = 60): AcpEvent {
        val e = events.poll(seconds, TimeUnit.SECONDS)
        assertNotNull("[$label] no event within $seconds s; core stderr: ${stderr.takeLast(10)}", e)
        return e!!
    }

    /** 一直取，取到满足 [stop] 的那一条为止（含），交回取到的全部。 */
    fun until(seconds: Long = 60, stop: (AcpEvent) -> Boolean): List<AcpEvent> {
        val got = mutableListOf<AcpEvent>()
        while (true) {
            val e = event(seconds)
            got.add(e)
            if (stop(e)) return got
        }
    }

    inline fun <reified T : AcpEvent> next(seconds: Long = 60): T {
        val e = until(seconds) { it is T }
        return e.last() as T
    }

    /** 先关核心的标准输入（核心读到头自己收尾退出，放掉会话的锁），等 adb 退出，再关连接。 */
    override fun close() {
        process.outputStream.close()
        val exited = process.waitFor(40, TimeUnit.SECONDS)
        if (!exited) process.destroy()
        client.close()
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        assertTrue("[$label] the core did not exit within 40 s after stdin closed", exited)
    }

    /** 把收发的每一行追加进 [file]。 */
    private class Recording(private val inner: LineTransport, file: File, label: String) : LineTransport {
        private val out = run {
            file.parentFile?.mkdirs()
            java.io.FileOutputStream(file, true).bufferedWriter(Charsets.UTF_8)
        }
        private var open = true

        init {
            synchronized(out) {
                out.write("# --- $label ---\n")
                out.flush()
            }
        }

        override fun readLine(): String? = inner.readLine()?.also { note("< ", it) }

        override fun writeLine(line: String) {
            note("> ", line)
            inner.writeLine(line)
        }

        private fun note(dir: String, line: String) = synchronized(out) {
            if (!open) return@synchronized
            out.write(dir)
            out.write(line)
            out.write("\n")
            out.flush()
        }

        override fun close() {
            inner.close()
            synchronized(out) {
                open = false
                out.close()
            }
        }
    }

    companion object {
        val enabled: Boolean get() = System.getenv("LITEMIYU_REAL_CORE") == "1"
    }
}
