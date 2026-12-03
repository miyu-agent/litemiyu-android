package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/** 重放的那一句里拼进去的文件拆回小条（核心 said.rs 的拼法）。 */
class SaidFilesTest {
    private val dir = "/data/data/io.github.miyu_agent.litemiyu/files/work/附件"
    private fun size(p: String) = if (p.endsWith("gone.bin")) -1L else 48L

    @Test
    fun anEmbeddedTextFileBecomesAChipAgain() {
        val said = "看看这个文件🙂\n$dir/会议纪要 🙂.md\n```\n# 标题\n这是帮手五十的测试文件 🙂\n```"
        val (text, files) = SaidFiles.split(said, ATTACH_FOLDER, ::size)
        assertEquals("看看这个文件🙂", text)
        assertEquals(listOf(SentFile("会议纪要 🙂.md", "$dir/会议纪要 🙂.md", 48)), files)
    }

    @Test
    fun linkedAndEmbeddedFilesInARowAndFencesInsideTheContent() {
        val said = "两份\n$dir/a.md\n```\n代码：\n```\nls\n```\n```\n$dir/gone.bin"
        val (text, files) = SaidFiles.split(said, ATTACH_FOLDER, ::size)
        assertEquals("两份", text)
        assertEquals(listOf("a.md" to 48L, "gone.bin" to -1L), files.map { it.name to it.size })
    }

    @Test
    fun onlyAFileWithoutWords() {
        val (text, files) = SaidFiles.split("$dir/notes.txt\n```\n内容\n```", ATTACH_FOLDER, ::size)
        assertEquals("", text)
        assertEquals(1, files.size)
    }

    @Test
    fun wordsThatOnlyLookLikeAPathStayWords() {
        // 不在「附件」里的路径、后面还有人打的字的，都不动
        val a = "看一下 /sdcard/Download/x.txt\n谢谢"
        assertEquals(a to emptyList<SentFile>(), SaidFiles.split(a, ATTACH_FOLDER, ::size))
        val b = "$dir/a.md\n然后呢🙂"
        assertEquals(b to emptyList<SentFile>(), SaidFiles.split(b, ATTACH_FOLDER, ::size))
        val c = "$dir/a.md\n```\n没有收尾"
        assertEquals(c to emptyList<SentFile>(), SaidFiles.split(c, ATTACH_FOLDER, ::size))
    }
}
