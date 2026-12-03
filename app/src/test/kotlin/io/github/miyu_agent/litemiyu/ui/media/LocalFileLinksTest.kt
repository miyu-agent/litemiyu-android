package io.github.miyu_agent.litemiyu.ui.media

import androidx.compose.ui.platform.UriHandler
import io.github.miyu_agent.litemiyu.engine.Step
import io.github.miyu_agent.litemiyu.engine.StepKind
import io.github.miyu_agent.litemiyu.engine.StepStatus
import io.github.miyu_agent.litemiyu.engine.ToolPicture
import io.github.miyu_agent.litemiyu.media.Pic
import io.github.miyu_agent.litemiyu.media.shownPictures
import io.github.miyu_agent.litemiyu.ui.markdown.looksLikePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 正文里点本机的文件出「用别的应用打开」；别的地址照旧交给系统；一步里要显示的图。 */
class LocalFileLinksTest {
    private val cwd: File = Files.createTempDirectory("work 🙂").toFile()

    private class Recorder : UriHandler {
        val opened = ArrayList<String>()
        override fun openUri(uri: String) {
            opened += uri
        }
    }

    @Test
    fun localFilesOpenTheActionsAndOtherAddressesGoToTheSystem() {
        val note = File(cwd, "笔记 🙂.md").apply { writeText("# 内容") }
        File(cwd, "子目录").mkdirs()
        val system = Recorder()
        val files = ArrayList<String>()
        val h = LocalFileUriHandler(cwd.path, listOf(cwd.path), system) { files += it }
        h.openUri("笔记 🙂.md")
        h.openUri("file://" + note.path)
        h.openUri(note.path)
        assertEquals(listOf(note.path, note.path, note.path), files)
        // 目录、不存在的、工作目录外面的本机路径：什么都不做，也不交给系统（系统打不开 file://）。
        h.openUri("file://" + File(cwd, "子目录").path)
        h.openUri("/etc/hosts")
        h.openUri(cwd.path + "/没有这个.txt")
        assertEquals(3, files.size)
        assertTrue(system.opened.isEmpty())
        h.openUri("https://example.com/页面")
        h.openUri("mailto:a@example.com")
        assertEquals(listOf("https://example.com/页面", "mailto:a@example.com"), system.opened)
    }

    @Test
    fun inlineCodeThatLooksLikeAnAbsolutePath() {
        assertTrue(looksLikePath("/data/data/io.github.miyu_agent.litemiyu/files/work/notes-1.md"))
        assertTrue(looksLikePath("/storage/emulated/0/LiteMiyu/附件/报告🙂.pdf"))
        assertTrue(looksLikePath("/storage/emulated/0/LiteMiyu/附件/会议纪要 🙂 (2).md"))
        assertFalse(looksLikePath("/compact 只留结论"))
        assertFalse(looksLikePath("/a/b\n/c/d"))
        assertFalse(looksLikePath("ls -la /tmp"))
        assertFalse(looksLikePath("a/b"))
        assertFalse(looksLikePath("/"))
    }

    @Test
    fun picturesShownForAStep() {
        fun step(kind: StepKind, status: StepStatus, path: String?, pics: List<ToolPicture> = emptyList()) =
            Step("1/c", kind, "read", "Read", null, null, path, status, "", emptyList(), null, 0, 1, pictures = pics)
        assertEquals(listOf(Pic.Path("/w/图表.png")), step(StepKind.READ, StepStatus.DONE, "/w/图表.png").shownPictures())
        assertTrue(step(StepKind.READ, StepStatus.FAILED, "/w/图表.png").shownPictures().isEmpty())
        assertTrue(step(StepKind.READ, StepStatus.DONE, "/w/notes.md").shownPictures().isEmpty())
        assertTrue(step(StepKind.EDIT, StepStatus.DONE, "/w/图表.png").shownPictures().isEmpty())
        assertEquals(
            listOf(Pic.Inline("iVBORw0KGgo=", "image/png")),
            step(StepKind.OTHER, StepStatus.DONE, null, listOf(ToolPicture("iVBORw0KGgo=", "image/png"))).shownPictures(),
        )
    }
}
