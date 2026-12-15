package io.github.miyu_agent.litemiyu.platform

import android.content.res.AssetManager
import android.util.Log
import java.io.File

/**
 * 随应用带来的技能：安装包里 `assets/skills/<名字>/` 下的文件。[installOnce] 在起核心之前调（[io.github.miyu_agent.litemiyu.engine.AndroidCore]），
 * 一个应用进程里只装一次，装法和规矩见 [BundledSkills]。出错只记日志：技能装不上不耽误核心起来。
 */
class AssetSkills(private val assets: AssetManager, litemiyuHome: File, filesDir: File) {
    private val installer = BundledSkills(File(litemiyuHome, "cache/skills"), File(filesDir, "bundled-skills.txt"))
    private var done = false

    @Synchronized
    fun installOnce() {
        if (done) return
        done = true
        try {
            val results = installer.install(load())
            Log.i(TAG, "bundled skills: " + results.joinToString { "${it.first} ${it.second}" })
            val retired = installer.retire(RETIRED)
            if (retired.isNotEmpty()) Log.i(TAG, "bundled skills removed: $retired")
        } catch (e: Exception) {
            Log.w(TAG, "bundled skills not installed: $e")
        }
    }

    /** 读出 `assets/skills/` 下的每个技能（文件夹里的文件，连子文件夹里的）。 */
    private fun load(): List<BundledSkill> =
        (assets.list(ROOT) ?: emptyArray()).sorted().map { name ->
            val files = LinkedHashMap<String, ByteArray>()
            collect("$ROOT/$name", "", files)
            BundledSkill(name, files)
        }

    private fun collect(at: String, prefix: String, into: MutableMap<String, ByteArray>) {
        for (entry in (assets.list(at) ?: emptyArray()).sorted()) {
            val path = "$at/$entry"
            val children = assets.list(path)
            if (children != null && children.isNotEmpty()) {
                collect(path, "$prefix$entry/", into)
            } else {
                into["$prefix$entry"] = assets.open(path).use { it.readBytes() }
            }
        }
    }

    companion object {
        private const val ROOT = "skills"

        /** 以前随应用带、现在不带了的技能：`web` 换成了随应用带的工具（[BundledTools]）。 */
        private val RETIRED = listOf("web")
        private const val TAG = "LiteMiyu"
    }
}
