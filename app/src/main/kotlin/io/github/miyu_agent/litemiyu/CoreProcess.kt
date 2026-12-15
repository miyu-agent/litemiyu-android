package io.github.miyu_agent.litemiyu

import io.github.miyu_agent.litemiyu.acp.LineReader
import io.github.miyu_agent.litemiyu.acp.LineTransport
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.TimeZone
import kotlin.concurrent.thread

/**
 * 一个按行说话的子进程。核心（`liblitemiyu.so acp`）在标准输入输出上说 ACP，一行一条消息；
 * 标准错误是日志。这个类不依赖界面，回调都在它自己的后台线程上调用。
 *
 * - 标准输出有两种读法：推送（默认，原型用）由一条线程按行交给 [Listener.onStdout]；拉取（`pullStdout`，ACP 客户端用）
 *   不起线程，由调用的一方经 [readLine] 自己读（[LineTransport] 的实现：读得慢时管道满了，核心的写会等着）。
 * - 标准错误由另一条线程按行交给 [Listener.onStderr]。
 * - [writeLine] 写一行到标准输入。
 * - [close] 关掉标准输入、结束进程。
 * - 进程退出后先等读线程读完剩下的输出（最多等 [DRAIN_MILLIS]），再调 [Listener.onExit]。拉取的标准输出不等：
 *   [readLine] 读到头自己返回 null。
 *
 * Android 7（API 24）没有 `Process.isAlive()`、`Process.waitFor(超时)`，所以退出状态由等待线程记在 [exitCode] 里。
 */
class CoreProcess private constructor(
    private val process: Process,
    private val listener: Listener,
    name: String,
    pullStdout: Boolean,
) : LineTransport {

    interface Listener {
        /** 推送模式下标准输出的一行；拉取模式下不会被调用。 */
        fun onStdout(line: String) {}
        fun onStderr(line: String)
        fun onExit(code: Int)
    }

    private val stdin: BufferedWriter = process.outputStream.bufferedWriter(Charsets.UTF_8)

    /** 进程的退出码；还在运行时是 null。 */
    @Volatile
    var exitCode: Int? = null
        private set

    val isRunning: Boolean get() = exitCode == null

    /** 拉取模式下读标准输出的；推送模式下是 null。 */
    private val stdout: LineReader? = if (pullStdout) LineReader(process.inputStream) else null

    init {
        val out = if (pullStdout) null else readLines(process.inputStream, "$name-stdout", listener::onStdout)
        val err = readLines(process.errorStream, "$name-stderr", listener::onStderr)
        thread(name = "$name-wait", isDaemon = true) {
            val code = waitForExit()
            // 子进程的子进程可能还拿着管道不放，所以只等一会儿。
            out?.join(DRAIN_MILLIS)
            err.join(DRAIN_MILLIS)
            exitCode = code
            listener.onExit(code)
        }
    }

    private fun waitForExit(): Int {
        while (true) {
            try {
                return process.waitFor()
            } catch (_: InterruptedException) {
                // 等待线程不会被别人打断；真被打断了就接着等。
            }
        }
    }

    /** 拉取模式下读标准输出的下一行，读到头返回 null；推送模式下不能调。只能由一条线程调。 */
    @Throws(IOException::class)
    override fun readLine(): String? = checkNotNull(stdout) { "stdout is pushed to the listener" }.readLine()

    /** 写一行（不带换行符）到标准输入并刷出去。进程已经退出或者管道断了时抛 [IOException]。 */
    @Throws(IOException::class)
    override fun writeLine(line: String) {
        require('\n' !in line) { "a message must fit on one line" }
        synchronized(stdin) {
            stdin.write(line)
            stdin.write("\n")
            stdin.flush()
        }
    }

    /** 边拼边写一行到标准输入（大图的 base64 一段一段写，不在内存里攒整行），写完加换行、刷出去。 */
    @Throws(IOException::class)
    override fun writeLineWith(body: (java.io.Writer) -> Unit) {
        synchronized(stdin) {
            body(stdin)
            stdin.write("\n")
            stdin.flush()
        }
    }

    /** 关掉标准输入（核心读到文件尾会自己退出），再结束进程。退出由 [Listener.onExit] 报告。 */
    override fun close() {
        synchronized(stdin) {
            try {
                stdin.close()
            } catch (_: IOException) {
                // 管道已经断了，进程多半已经退出，接着结束它就行。
            }
        }
        process.destroy()
    }

    companion object {
        private const val DRAIN_MILLIS = 2_000L

        /** 启动 [command]。[environment] 加在继承来的环境变量上（原有的 PATH 等保留）。 */
        @Throws(IOException::class)
        fun start(
            command: List<String>,
            environment: Map<String, String>,
            directory: File?,
            listener: Listener,
            name: String = File(command.first()).name,
            pullStdout: Boolean = false,
        ): CoreProcess {
            val builder = ProcessBuilder(command)
            builder.environment().putAll(environment)
            if (directory != null) builder.directory(directory)
            return CoreProcess(builder.start(), listener, name, pullStdout)
        }

        /** 启动核心：`<nativeLibraryDir>/liblitemiyu.so <args…>`，环境变量和目录见 [CorePaths]。 */
        @Throws(IOException::class)
        fun core(paths: CorePaths, args: List<String>, listener: Listener, pullStdout: Boolean = false): CoreProcess {
            paths.prepare()
            return start(listOf(paths.executable.path) + args, paths.environment(), paths.home, listener, "core", pullStdout)
        }

        private fun readLines(stream: InputStream, name: String, sink: (String) -> Unit): Thread =
            thread(name = name, isDaemon = true) {
                try {
                    stream.bufferedReader(Charsets.UTF_8).useLines { lines -> lines.forEach(sink) }
                } catch (_: IOException) {
                    // 进程被结束时管道会断，读到这里就算读完了。
                }
            }
    }
}

/**
 * 核心用到的路径。核心在 nativeLibraryDir 里（安装时解压出来、可以执行），数据都在应用的私有目录里。
 *
 * 交给核心的目录一律是真实路径（[real]）：系统给的 `filesDir`、`cacheDir` 是 `/data/user/0/…`，`/data/user/0` 是指向
 * `/data/data` 的符号链接；核心有的写文件的地方不许路上有链接（存提示词会报 `Too many symbolic links encountered`）。
 */
class CorePaths(nativeLibraryDir: File, filesDir: File, cacheDir: File) {
    val executable = File(nativeLibraryDir, "liblitemiyu.so")
    /** 应用私有的 files 目录（真实路径）。 */
    val files: File = real(filesDir)
    val cacheDir: File = real(cacheDir)
    val litemiyuHome = File(files, "litemiyu")

    /** 随应用带的工具（[io.github.miyu_agent.litemiyu.platform.BundledTools]）：核心经 `LITEMIYU_BUNDLED_TOOLS` 读这个目录（核心 AD-107）。 */
    val bundledTools = File(litemiyuHome, "bundled-tools")
    val home = File(files, "home")
    val work = File(files, "work")

    /**
     * 交给核心的环境变量。
     *
     * - `TZ`：系统时区的名字（例如 `Asia/Shanghai`）。Android 没有 `/etc/localtime`，核心只能从 `TZ` 得知时区，
     *   再到系统打包的时区数据里查；不给就一律当 UTC。每次启动时现取，用户改了时区以后新起的核心就用新的。
     * - `TMPDIR`：Rust 标准库在 Android 上默认用 `/data/local/tmp`，应用写不了，所以指到应用的缓存目录。
     * - `LITEMIYU_BUNDLED_TOOLS`：随应用带的工具（`web`）在哪（[bundledTools]）。核心在 Android 上只从这里知道「随程序装的」那一级
     *   （核心在 nativeLibraryDir 里，旁边放不进文件）；没有这个变量那一级是空的。
     */
    fun environment(): Map<String, String> = mapOf(
        "LITEMIYU_HOME" to litemiyuHome.path,
        "HOME" to home.path,
        "TMPDIR" to cacheDir.path,
        "TZ" to TimeZone.getDefault().id,
        "LITEMIYU_BUNDLED_TOOLS" to bundledTools.path,
    )

    /** 建好 [environment] 里指到的目录和会话的工作目录。启动任何子进程之前调用。 */
    fun prepare() {
        for (dir in listOf(litemiyuHome, home, work, cacheDir)) {
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create directory ${dir.path}")
        }
    }

    companion object {
        /**
         * [path] 的真实路径：去掉路上的符号链接、`.`、`..`。交给核心的目录（环境变量里的、会话的工作目录）都经过这里。
         * 读不了（权限不够、路径太怪）时原样交回，由核心报错。
         */
        fun real(path: File): File = try {
            path.canonicalFile
        } catch (_: IOException) {
            path.absoluteFile
        }

        fun real(path: String): String = real(File(path)).path
    }
}
