package io.github.miyu_agent.litemiyu.platform

import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** 一个随应用带来的技能：名字（也是文件夹名）和它的文件（相对路径 → 内容）。 */
class BundledSkill(val name: String, val files: Map<String, ByteArray>)

/**
 * 把随应用带来的技能（`assets/skills/<名字>/`，[AssetSkills]）装进核心的自带技能目录 [target]
 * （`$LITEMIYU_HOME/cache/skills`：核心把这里的每个文件夹都当自带的技能列出来，设置里标「自带」，和核心自己的 skill-creator 一样）。
 *
 * 规矩：
 * - 文件夹不在、也没装过：装上。
 * - 是我们装的、文件一个字没改过：内容和这一版带的不一样时换成这一版（多出来的旧文件删掉）；一样的什么都不做。
 * - 是我们装的、但有文件被改过或者删掉了（人或者 AI 改的）：不动，以后的版本也不再覆盖。
 * - 是我们装的、整个文件夹没了（被删掉了）：不再装回来。
 * - 文件夹在、但不是我们装的：不动。
 * - 关掉的技能：开关在核心的配置里（`features.skill-<名字>`），这里不碰，换了版本也照旧关着。
 *
 * 装过什么记在 [record]（应用自己的文件，不在核心的目录里）：每个文件一行「名字、相对路径、写进去的内容的 SHA-256」。
 * `.md` 文件里的 `{skill_dir}` 换成这个技能装好以后的绝对路径（技能里写给 AI 的命令用它），记的是换过以后的校验值。
 * 不依赖 Android：设备上由 [AssetSkills] 读出 [BundledSkill]，单元测试直接给。
 */
class BundledSkills(private val target: File, private val record: File) {

    /** 一个技能这一次的结果。 */
    enum class Outcome { INSTALLED, UPDATED, UNCHANGED, KEPT_MODIFIED, KEPT_DELETED, KEPT_FOREIGN }

    /** 装 [skills]，交回每个技能的结果（照给的先后）。读写出错时抛 [IOException]，已经写好的照记。 */
    @Throws(IOException::class)
    fun install(skills: List<BundledSkill>): List<Pair<String, Outcome>> {
        val known = readRecord()
        val results = ArrayList<Pair<String, Outcome>>()
        try {
            for (skill in skills) {
                require(skill.name.length <= 64 && NAME.matches(skill.name)) { "bad skill name: ${skill.name}" }
                results += skill.name to installOne(skill, known)
            }
        } finally {
            writeRecord(known)
        }
        return results
    }

    /**
     * 不再随应用带的技能（[names]）：我们装的（记在 [record] 里的）整个文件夹删掉，改过的也删（它换成了同名的随应用带的工具，留着会有两个
     * `web`），记录里去掉；不是我们装的、没装过的不动。交回删了的名字。`web` 2026-12-15 起换成工具（[BundledTools]），升级上来的旧安装
     * 里那一份由这里清掉。
     */
    @Throws(IOException::class)
    fun retire(names: List<String>): List<String> {
        val known = readRecord()
        val gone = names.filter { it in known }
        for (name in gone) {
            val dir = File(target, name)
            if (dir.exists() && !dir.deleteRecursively()) throw IOException("cannot remove ${dir.path}")
            known.remove(name)
        }
        if (gone.isNotEmpty()) writeRecord(known)
        return gone
    }

    private fun installOne(skill: BundledSkill, known: MutableMap<String, Map<String, String>>): Outcome {
        val dir = File(target, skill.name)
        val wanted = skill.files.mapValues { (path, bytes) ->
            require(safePath(path)) { "bad file path in ${skill.name}: $path" }
            if (path.endsWith(".md")) bytes.toString(Charsets.UTF_8).replace(PLACEHOLDER, dir.path).toByteArray(Charsets.UTF_8) else bytes
        }
        val mine = known[skill.name]
        if (mine == null) {
            if (dir.exists()) return Outcome.KEPT_FOREIGN
            write(dir, wanted, emptyMap())
            known[skill.name] = wanted.mapValues { sha256(it.value) }
            return Outcome.INSTALLED
        }
        if (!dir.exists()) return Outcome.KEPT_DELETED
        val untouched = mine.all { (path, sum) -> File(dir, path).let { it.isFile && sha256(it.readBytes()) == sum } }
        if (!untouched) return Outcome.KEPT_MODIFIED
        val sums = wanted.mapValues { sha256(it.value) }
        if (sums == mine) return Outcome.UNCHANGED
        write(dir, wanted, mine)
        known[skill.name] = sums
        return Outcome.UPDATED
    }

    /** 写 [files] 进 [dir]（每个先写旁边的临时文件再改名）；[old] 里有、这一版没有的文件删掉。 */
    private fun write(dir: File, files: Map<String, ByteArray>, old: Map<String, String>) {
        for ((path, bytes) in files) {
            val file = File(dir, path)
            val parent = file.parentFile!!
            if (!parent.isDirectory && !parent.mkdirs()) throw IOException("cannot create ${parent.path}")
            val temporary = File(parent, ".${file.name}.part")
            temporary.writeBytes(bytes)
            if (!temporary.renameTo(file)) {
                temporary.delete()
                throw IOException("cannot write ${file.path}")
            }
        }
        for (path in old.keys - files.keys) File(dir, path).delete()
    }

    private fun readRecord(): MutableMap<String, Map<String, String>> {
        val known = LinkedHashMap<String, MutableMap<String, String>>()
        if (!record.isFile) return LinkedHashMap()
        for (line in record.readLines(Charsets.UTF_8)) {
            if (line.isEmpty() || line.startsWith("#")) continue
            val parts = line.split('\t')
            if (parts.size != 3 || !NAME.matches(parts[0]) || !safePath(parts[1])) continue
            known.getOrPut(parts[0]) { LinkedHashMap() }[parts[1]] = parts[2]
        }
        return LinkedHashMap(known)
    }

    private fun writeRecord(known: Map<String, Map<String, String>>) {
        val text = buildString {
            append(HEADER).append('\n')
            for ((name, files) in known) for ((path, sum) in files) append(name).append('\t').append(path).append('\t').append(sum).append('\n')
        }
        record.parentFile?.mkdirs()
        val temporary = File(record.path + ".part")
        temporary.writeText(text, Charsets.UTF_8)
        if (!temporary.renameTo(record)) throw IOException("cannot write ${record.path}")
    }

    companion object {
        /** `.md` 里换成技能装好以后的绝对路径的占位。 */
        const val PLACEHOLDER = "{skill_dir}"
        private const val HEADER = "# bundled skills installed by LiteMiyu for Android: name, file, sha256"
        /** 技能的名字：同核心的规矩（小写字母、数字、单个 `-`，1 到 64 个字）。 */
        private val NAME = Regex("[a-z0-9]+(-[a-z0-9]+)*")

        /** 相对路径：不空、不以 `/` 开头、没有 `.`、`..` 这样的段、没有制表符和换行。 */
        fun safePath(path: String): Boolean =
            path.isNotEmpty() && !path.startsWith("/") && path.length <= 200 &&
                path.none { it == '\t' || it == '\n' || it == '\r' || it == '\\' } &&
                path.split('/').none { it.isEmpty() || it == "." || it == ".." }

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
