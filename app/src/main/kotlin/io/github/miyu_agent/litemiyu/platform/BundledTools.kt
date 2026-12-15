package io.github.miyu_agent.litemiyu.platform

import android.content.res.AssetManager
import android.util.Log
import java.io.File
import java.io.IOException

/**
 * 随应用带的工具（安装包里的 `assets/tools/<名字>`，现在只有 `web`）放进 [dir]（`<files>/litemiyu/bundled-tools`，[io.github.miyu_agent.litemiyu.CorePaths.bundledTools]）。
 * 核心从环境变量 `LITEMIYU_BUNDLED_TOOLS` 知道这个目录（核心 AD-107），把里面有执行位的文件当「随程序装的」那一级工具：模型用
 * `"$LITEMIYU_BIN" tool <名字>` 调，开关是 `features.<名字>`（设置里「随应用带的工具」那一页，`_litemiyu/tools/list`、`tools/set`）。
 *
 * 这个目录整个归应用管（核心只读，人、AI 自己的工具放全局工具目录 `config/tools/`）：每次起核心以前照这一版带的写一遍，内容一样的不写，
 * 不一样的（换了版本、被改了）照这一版覆盖，这一版不再带的删掉。每个文件先写旁边的临时文件再改名，权限 755
 * （核心照 `#!` 交给 `/system/bin/sh` 跑，只认有执行位的）。不依赖 Android：设备上由 [AssetTools] 读出，单元测试直接给。
 */
class BundledTools(private val dir: File) {
    /** 放 [tools]（名字 → 内容），交回这一次写了的名字。读写出错时抛 [IOException]。 */
    @Throws(IOException::class)
    fun install(tools: Map<String, ByteArray>): List<String> {
        for (name in tools.keys) require(NAME.matches(name)) { "bad tool name: $name" }
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create ${dir.path}")
        val written = ArrayList<String>()
        for ((name, bytes) in tools.entries.sortedBy { it.key }) {
            val file = File(dir, name)
            if (file.isFile && file.canExecute() && file.readBytes().contentEquals(bytes)) continue
            val temporary = File(dir, ".$name.part")
            temporary.writeBytes(bytes)
            if (!temporary.setReadable(true, false) || !temporary.setExecutable(true, false) || !temporary.renameTo(file)) {
                temporary.delete()
                throw IOException("cannot write ${file.path}")
            }
            written += name
        }
        for (old in dir.listFiles().orEmpty()) {
            if (old.name !in tools && !old.delete()) throw IOException("cannot remove ${old.path}")
        }
        return written
    }

    companion object {
        /** 核心认的工具名（核心 `tooldir`）：不以 `.`、`-` 开头，没有空白和 `/`。 */
        private val NAME = Regex("^[^.\\-\\s/][^\\s/]*$")
    }
}

/** 读安装包里 `assets/tools/` 下的工具交给 [BundledTools]：一个应用进程里只放一次，出错只记日志（工具放不上不耽误核心起来）。 */
class AssetTools(private val assets: AssetManager, dir: File) {
    private val installer = BundledTools(dir)
    private var done = false

    @Synchronized
    fun installOnce() {
        if (done) return
        done = true
        try {
            val tools = (assets.list(ROOT) ?: emptyArray()).associateWith { name -> assets.open("$ROOT/$name").use { it.readBytes() } }
            Log.i(TAG, "bundled tools written: ${installer.install(tools)}")
        } catch (e: Exception) {
            Log.w(TAG, "bundled tools not installed: $e")
        }
    }

    companion object {
        private const val ROOT = "tools"
        private const val TAG = "LiteMiyu"
    }
}
