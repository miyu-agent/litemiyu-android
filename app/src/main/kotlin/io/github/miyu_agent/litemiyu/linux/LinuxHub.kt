package io.github.miyu_agent.litemiyu.linux

import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

/**
 * 页面和前台服务用的「Linux 环境」：装了哪些、正在用的、在装的（[jobs]）、删、开关、可用空间。和 Engine 一样由 Application 持有，
 * 不随页面重建；量大小、删、扫进程都在后台线程上。逻辑在 [LinuxJobs]、[LinuxStore]、[LinuxSpace] 里，这里只接 Android。
 *
 * 「在 Linux 环境里运行命令」的开关存在应用自己的设置里；开关、正在用的、装、删变了就重写给核心的规格（[LinuxSpec]）。
 * 应用起来时也写一遍：应用更新以后 nativeLibraryDir 的路径会变。
 */
class LinuxHub(context: Context, private val scope: CoroutineScope) {
    private val app = context.applicationContext
    val linux = AndroidLinux(app)
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val procs = LinuxProcs()

    val jobs = LinuxJobs(Backend(), Executors.newSingleThreadExecutor { r -> Thread(r, "linux-install") }, SystemClock::elapsedRealtime)

    /** 表里每一项现在的状态（[refresh] 以后才有；null 是还没量过）。 */
    private val _states = MutableStateFlow<List<DistroState>?>(null)
    val states: StateFlow<List<DistroState>?> = _states.asStateFlow()

    /** 应用私有目录所在的分区还剩多少字节。 */
    private val _free = MutableStateFlow(0L)
    val free: StateFlow<Long> = _free.asStateFlow()

    /** 正在删的发行版。 */
    private val _deleting = MutableStateFlow<Set<String>>(emptySet())
    val deleting: StateFlow<Set<String>> = _deleting.asStateFlow()

    /** 装好的里面哪几个已经有 Python 和 git。 */
    private val _tools = MutableStateFlow<Set<String>>(emptySet())
    val tools: StateFlow<Set<String>> = _tools.asStateFlow()

    private val _runCommands = MutableStateFlow(prefs.getBoolean(KEY_RUN, true))

    /** 「在 Linux 环境里运行命令」的开关（默认开；核心接上以前不生效，页面照实写）。 */
    val runCommands: StateFlow<Boolean> = _runCommands.asStateFlow()

    /** 这台设备有没有能装的发行版（表里有这台设备的 ABI 的包）。没有的不显示引导那一步。 */
    val available: Boolean = linux.table.distros.any { it.abiFor(linux.abis) != null }

    fun start() {
        scope.launch {
            withContext(Dispatchers.IO) {
                // 上次装到一半被结束的（进程没了，没人在装）：解到一半的删掉，下好的包留着接着用
                for (d in linux.table.distros) {
                    val staging = linux.layout.staging(d.id)
                    if (AndroidFs.present(staging)) quietly("delete ${staging.name}") { AndroidFs.deleteTree(staging) }
                }
                writeSpec()
            }
            refresh()
        }
        // 一件事结束了（装好、没成）就重新量一遍
        scope.launch {
            jobs.tasks.map { list -> list.filter { !it.active }.map { it.id to it.phase } }.distinctUntilChanged().collect { refresh() }
        }
    }

    /** 重新量：每一项的状态、可用空间、谁有 Python 和 git。 */
    fun refresh() {
        scope.launch {
            val (list, free, tools) = withContext(Dispatchers.IO) {
                val list = linux.store.list()
                val tools = list.filter { it.status is DistroStatus.Ready && hasTools(it.distro.id) }.mapTo(HashSet()) { it.distro.id }
                Triple(list, linux.freeSpace(linux.layout.dir.takeIf { it.isDirectory } ?: app.filesDir), tools)
            }
            _states.value = list
            _free.value = free
            _tools.value = tools
        }
    }

    fun install(id: String, withTools: Boolean) {
        jobs.install(id, withTools)
    }

    fun setupTools(id: String) {
        jobs.setupTools(id)
    }

    fun cancel(id: String) = jobs.cancel(id)

    /** 前台服务通知上的「取消」：取消正在做的那一件。 */
    fun cancelCurrent() {
        jobs.current?.let { jobs.cancel(it.id) }
    }

    fun setActive(id: String) {
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching { linux.store.setActive(id) }.onFailure { Log.w(TAG, "linux: cannot set active: $it") }
                writeSpec()
            }
            refresh()
        }
    }

    fun setRunCommands(on: Boolean) {
        _runCommands.value = on
        prefs.edit().putBoolean(KEY_RUN, on).apply()
        scope.launch { withContext(Dispatchers.IO) { writeSpec() } }
    }

    /** [id] 里在跑的命令（后台线程上扫 `/proc`）。 */
    suspend fun running(id: String): List<LinuxProcs.Running> =
        withContext(Dispatchers.IO) { procs.running(linux.layout.root(id).canonicalFile) }

    /** 结束这几条（先子后父）。 */
    suspend fun stop(list: List<LinuxProcs.Running>) = withContext(Dispatchers.IO) {
        for (r in list) for (pid in r.tree) if (pid != Process.myPid()) Process.sendSignal(pid, Process.SIGNAL_KILL)
    }

    /**
     * 删 [id]（根文件系统、下了一半的包）。删的是正在用的时：还有别的装好的就换成第一个，没有就不再用任何一个。交回换成了哪一个。
     */
    fun delete(id: String) {
        if (id in _deleting.value) return
        _deleting.value = _deleting.value + id
        scope.launch {
            withContext(Dispatchers.IO) {
                val wasActive = linux.store.active() == id
                // 先让规格不再指着它（核心下一条命令就回到 Android 的 sh），再删：删到一半的根文件系统不会被当成能用的
                if (wasActive) {
                    linux.store.clearActive()
                    writeSpec()
                }
                try {
                    linux.store.delete(id)
                } catch (e: IOException) {
                    Log.w(TAG, "linux: delete $id: $e")
                }
                if (wasActive) nextActive(id)?.let { quietly("set active $it") { linux.store.setActive(it) } }
                writeSpec()
            }
            jobs.dismiss(id)
            _deleting.value = _deleting.value - id
            refresh()
        }
    }

    /** 删了正在用的 [id] 以后换成哪一个：别的装好的里面照表里的先后第一个。 */
    fun nextActive(id: String): String? = linux.table.distros.firstOrNull { it.id != id && linux.store.installed(it.id) != null }?.id

    /** 这个发行版的包管理器这一版会不会装 Python 和 git（[ToolsScript.script]）。 */
    fun toolsSupported(id: String): Boolean = linux.table[id]?.let { ToolsScript.script(it.packageManager) != null } == true

    private fun hasTools(id: String): Boolean {
        val root = linux.layout.root(id)
        if (!ToolsScript.PROGRAMS.all { File(root, it).exists() }) return false
        val status = File(root, ToolsScript.DPKG_STATUS)
        return !status.isFile || !ToolsScript.dpkgUnfinished(status.readText(Charsets.UTF_8))
    }

    /** 重写给核心的规格和 run.sh（后台线程）。 */
    private fun writeSpec() {
        try {
            val active = linux.store.active()
            val distro = active?.let { linux.table[it] }
            val entry = if (active != null && distro != null) entry(active, distro) else null
            LinuxSpec.write(linux.layout, _runCommands.value, entry)
        } catch (e: Exception) {
            Log.w(TAG, "linux: cannot write the spec: $e")
        }
    }

    private fun entry(id: String, distro: Distro): LinuxSpec.Entry {
        val root = linux.layout.root(id).canonicalFile
        val shell = if (File(root, "bin/bash").exists()) "/bin/bash" else "/bin/sh"
        return LinuxSpec.Entry(
            id = id,
            name = "${distro.name.en} ${distro.version}",
            argv = linux.command.prefix(root, distro).let { a -> if (linux.badProot) listOf(a[0] + ".missing") + a.drop(1) else a },
            outside = linux.command.outside(),
            inside = linux.command.inside(distro, "dumb"),
            shell = shell,
            install = LinuxSpec.installCommand(distro.packageManager),
        )
    }

    private inner class Backend : LinuxBackend {
        override fun install(id: String, progress: (InstallProgress) -> Unit, cancel: Cancel): InstallResult =
            linux.installer.install(id, null, progress, cancel, linux.dnsServers())

        override fun discardStaging(id: String) {
            val staging = linux.layout.staging(id)
            if (AndroidFs.present(staging)) quietly("delete ${staging.name}") { AndroidFs.deleteTree(staging) }
        }

        override fun installed(id: String) {
            if (linux.store.active() == null) quietly("set active $id") { linux.store.setActive(id) }
            writeSpec()
        }

        override fun toolsScript(id: String): String? = linux.table[id]?.let { ToolsScript.script(it.packageManager) }

        override fun run(id: String, script: String, line: (String) -> Unit, cancel: Cancel): Int {
            val distro = requireNotNull(linux.table[id])
            val root = linux.layout.root(id).canonicalFile
            val launch = linux.command.build(root, distro, listOf("/bin/sh", "-c", script), term = "dumb")
            val process = launch.processBuilder().redirectErrorStream(true).also(::quietInput).start()
            // Android 8 以前没有 Redirect：标准输入那根管道马上关掉，读到的是文件尾（同 /dev/null）
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) process.outputStream.close()
            cancel.onCancel {
                // PRoot 带 --kill-on-exit，但被 SIGKILL 的 PRoot 来不及收拾：照进程树从下往上结束（只找自己起的那个 PRoot）
                val mine = procs.running(root).filter { r -> r.tree.isNotEmpty() && parentOf(r.pid) == Process.myPid() }
                for (r in mine) for (pid in r.tree) Process.sendSignal(pid, Process.SIGNAL_KILL)
                process.destroy()
            }
            process.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines -> lines.forEach(line) }
            val code = process.waitFor()
            cancel.onCancel(null)
            return code
        }
    }

    /**
     * 包管理器的标准输入接 /dev/null（同核心起命令：stdin 是 /dev/null，stdout、stderr 接同一根管道）。原来是 ProcessBuilder 默认的
     * 一根管道、一直开着没人写：读标准输入的配置脚本会一直等，[docs/03 第八节] 后台装 Debian 时 ca-certificates 配置失败的事见 h68 笔记。
     */
    private fun quietInput(builder: ProcessBuilder) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) builder.redirectInput(ProcessBuilder.Redirect.from(File("/dev/null")))
    }

    /** 做一件出错也不要紧的事（删解到一半的、设正在用的）：出错只记日志。 */
    private inline fun quietly(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.w(TAG, "linux: $what: $e")
        }
    }

    private fun parentOf(pid: Int): Int? = try {
        LinuxProcs.parsePpid(File("/proc/$pid/stat").readText(Charsets.UTF_8))
    } catch (_: IOException) {
        null
    }

    companion object {
        private const val TAG = "LiteMiyu"
        private const val PREFS = "linux"
        private const val KEY_RUN = "run_commands"
    }
}
