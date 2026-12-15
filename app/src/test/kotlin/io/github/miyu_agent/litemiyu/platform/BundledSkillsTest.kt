package io.github.miyu_agent.litemiyu.platform

import io.github.miyu_agent.litemiyu.platform.BundledSkills.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BundledSkillsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val target by lazy { File(temp.root, "litemiyu/cache/skills") }
    private val record by lazy { File(temp.root, "files/bundled-skills.txt") }
    private fun installer() = BundledSkills(target, record)

    private fun skill(name: String, vararg files: Pair<String, String>) =
        BundledSkill(name, files.associate { it.first to it.second.toByteArray() })

    private val webV1 = skill(
        "web",
        "SKILL.md" to "---\nname: web\n---\nRun `sh {skill_dir}/web.sh search \"天气 🌧\"`.\n",
        "web.sh" to "#!/bin/sh\necho v1\n",
        "lib/json.awk" to "{ print }\n",
    )
    private val webV2 = skill(
        "web",
        "SKILL.md" to "---\nname: web\n---\nRun `sh {skill_dir}/web.sh` (v2，中文).\n",
        "web.sh" to "#!/bin/sh\necho v2\n",
    )

    @Test
    fun installsAFreshSkillAndFillsInItsFolder() {
        assertEquals(listOf("web" to Outcome.INSTALLED), installer().install(listOf(webV1)))
        val dir = File(target, "web")
        assertEquals("---\nname: web\n---\nRun `sh ${dir.path}/web.sh search \"天气 🌧\"`.\n", File(dir, "SKILL.md").readText())
        assertEquals("#!/bin/sh\necho v1\n", File(dir, "web.sh").readText())
        assertEquals("{ print }\n", File(dir, "lib/json.awk").readText())
        assertTrue(record.readText().contains("web\tlib/json.awk\t"))
        assertFalse("no temporary files left", dir.walk().any { it.name.endsWith(".part") })
    }

    @Test
    fun theSameVersionAgainChangesNothing() {
        installer().install(listOf(webV1))
        val before = File(target, "web/web.sh").lastModified()
        assertEquals(listOf("web" to Outcome.UNCHANGED), installer().install(listOf(webV1)))
        assertEquals(before, File(target, "web/web.sh").lastModified())
    }

    @Test
    fun anUntouchedOldVersionIsReplacedAndDroppedFilesGo() {
        installer().install(listOf(webV1))
        assertEquals(listOf("web" to Outcome.UPDATED), installer().install(listOf(webV2)))
        assertEquals("#!/bin/sh\necho v2\n", File(target, "web/web.sh").readText())
        assertTrue(File(target, "web/SKILL.md").readText().contains("(v2，中文)"))
        assertFalse(File(target, "web/lib/json.awk").exists())
        assertEquals(listOf("web" to Outcome.UNCHANGED), installer().install(listOf(webV2)))
    }

    @Test
    fun aFileTheUserAddedDoesNotBlockAnUpdateAndStays() {
        installer().install(listOf(webV1))
        File(target, "web/notes.txt").writeText("我的笔记 ✍")
        assertEquals(listOf("web" to Outcome.UPDATED), installer().install(listOf(webV2)))
        assertEquals("我的笔记 ✍", File(target, "web/notes.txt").readText())
    }

    @Test
    fun anEditedSkillIsNeverOverwritten() {
        installer().install(listOf(webV1))
        File(target, "web/web.sh").writeText("#!/bin/sh\necho mine\n")
        assertEquals(listOf("web" to Outcome.KEPT_MODIFIED), installer().install(listOf(webV2)))
        assertEquals("#!/bin/sh\necho mine\n", File(target, "web/web.sh").readText())
        assertTrue(File(target, "web/lib/json.awk").exists())
        // 下一版也照样不动。
        assertEquals(listOf("web" to Outcome.KEPT_MODIFIED), installer().install(listOf(webV1)))
    }

    @Test
    fun aDeletedFileCountsAsAnEdit() {
        installer().install(listOf(webV1))
        assertTrue(File(target, "web/lib/json.awk").delete())
        assertEquals(listOf("web" to Outcome.KEPT_MODIFIED), installer().install(listOf(webV2)))
        assertTrue(File(target, "web/SKILL.md").readText().contains("web.sh search"))
    }

    @Test
    fun aDeletedSkillIsNotBroughtBack() {
        installer().install(listOf(webV1))
        assertTrue(File(target, "web").deleteRecursively())
        assertEquals(listOf("web" to Outcome.KEPT_DELETED), installer().install(listOf(webV2)))
        assertFalse(File(target, "web").exists())
        assertEquals(listOf("web" to Outcome.KEPT_DELETED), installer().install(listOf(webV2)))
    }

    @Test
    fun aFolderWeDidNotPutThereIsLeftAlone() {
        File(target, "web").mkdirs()
        File(target, "web/SKILL.md").writeText("someone else's")
        assertEquals(listOf("web" to Outcome.KEPT_FOREIGN), installer().install(listOf(webV1)))
        assertEquals("someone else's", File(target, "web/SKILL.md").readText())
    }

    @Test
    fun skillsAreHandledOneByOne() {
        val other = skill("linux-setup", "SKILL.md" to "装 Python 和 git\n")
        installer().install(listOf(webV1, other))
        File(target, "web").deleteRecursively()
        assertEquals(
            listOf("web" to Outcome.KEPT_DELETED, "linux-setup" to Outcome.UNCHANGED),
            installer().install(listOf(webV1, other)),
        )
    }

    @Test
    fun badNamesAndPathsAreRefused() {
        for (bad in listOf("Web", "web/../x", "-web", "web--x", "", "x".repeat(65))) {
            val thrown = runCatching { installer().install(listOf(skill(bad, "SKILL.md" to "x"))) }.exceptionOrNull()
            assertTrue("name $bad", thrown is IllegalArgumentException)
        }
        for (bad in listOf("../x", "/etc/x", "a/../b", "a//b", "./a", "a\tb", "a\\b")) {
            val thrown = runCatching { installer().install(listOf(skill("web", bad to "x"))) }.exceptionOrNull()
            assertTrue("path $bad", thrown is IllegalArgumentException)
        }
        assertFalse(File(temp.root, "etc").exists())
    }

    @Test
    fun aDamagedRecordLineIsIgnored() {
        installer().install(listOf(webV1))
        record.appendText("garbage line\n../x\tSKILL.md\tabc\n")
        assertEquals(listOf("web" to Outcome.UNCHANGED), installer().install(listOf(webV1)))
    }

    @Test
    fun aRetiredSkillWeInstalledIsRemovedEvenIfEdited() {
        // web 从技能换成了随应用带的工具（AL-3e）：升级上来的旧安装里我们装的那一份清掉，改过的也清（同名的工具会顶替它）
        installer().install(listOf(webV1, skill("linux-setup", "SKILL.md" to "装 Linux 🐧\n")))
        File(target, "web/web.sh").writeText("#!/bin/sh\necho 改过\n")
        assertEquals(listOf("web"), installer().retire(listOf("web", "nope")))
        assertFalse(File(target, "web").exists())
        assertTrue(File(target, "linux-setup/SKILL.md").isFile)
        assertFalse(record.readText().contains("web\t"))
        assertTrue(record.readText().contains("linux-setup\t"))
        // 再来一次什么都不做
        assertEquals(emptyList<String>(), installer().retire(listOf("web")))
    }

    @Test
    fun aRetiredNameThatIsNotOursIsLeftAlone() {
        File(target, "web").mkdirs()
        File(target, "web/SKILL.md").writeText("别人放的🙂")
        assertEquals(emptyList<String>(), installer().retire(listOf("web")))
        assertEquals("别人放的🙂", File(target, "web/SKILL.md").readText())
    }
}
