package io.github.miyu_agent.litemiyu.markdown.code

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 时间线里一次着完色的几处（[ColorText]）：命令、读文件的结果、差异的一行一行；照路径认语言。 */
class ColorTextTest {
    private fun spansText(text: String, s: Spans): List<Pair<String, Int>> = (0 until s.count).map { text.substring(s.start(it), s.end(it)) to s.kind(it) }

    @Test
    fun languageFromPath() {
        assertEquals("python", CodeLanguages.forPath("/storage/emulated/0/LiteMiyu/项目🙂/main.py").toString())
        assertEquals("rust", CodeLanguages.forPath("src/lib.RS").toString())
        assertEquals("java", CodeLanguages.forPath("build.gradle.kts").toString())
        assertEquals("typescript", CodeLanguages.forPath("a/b.tsx").toString())
        assertEquals("yaml", CodeLanguages.forPath(".github/workflows/ci.yml").toString())
        assertEquals("dockerfile", CodeLanguages.forPath("/x/Dockerfile").toString())
        assertEquals("makefile", CodeLanguages.forPath("Makefile").toString())
        assertEquals("bash", CodeLanguages.forPath("tools/run.sh").toString())
        assertNull("没有扩展名", CodeLanguages.forPath("README"))
        assertNull("点开头的文件", CodeLanguages.forPath(".bashrc"))
        assertNull("不认识的", CodeLanguages.forPath("notes.txt"))
        assertNull("点结尾", CodeLanguages.forPath("a."))
    }

    @Test
    fun commandsAreShell() {
        val cmd = "cd /storage/emulated/0/项目 && grep -rn \"TODO 🙂\" src --include=*.kt | head -n 40\necho \$HOME # 完"
        val p = spansText(cmd, ColorText.whole(CodeLanguages.find("bash")!!, cmd))
        assertTrue(p.contains("-rn" to Tok.PARAMETER))
        assertTrue(p.contains("\"TODO 🙂\"" to Tok.STRING))
        assertTrue(p.contains("--include=" to Tok.PARAMETER) || p.contains("--include" to Tok.PARAMETER))
        assertTrue(p.contains("\$HOME" to Tok.MACRO))
        assertTrue(p.contains("# 完" to Tok.COMMENT))
    }

    @Test
    fun readResultsColourOnlyAfterTheLineNumber() {
        val out = "1\t\"\"\"模块说明\n2\t多行 🙂\n3\t\"\"\"\n4\tdef f():\n5\t    return 42  # 注\n(Lines 1-5 of 90. Next: offset=6.)"
        val spans = ColorText.numbered(CodeLanguages.find("python")!!, out)
        val p = spansText(out, spans)
        val lineStarts = listOf(0) + out.indices.filter { out[it] == '\n' }.map { it + 1 }
        assertTrue("行号不上色：没有一段从一行的开头起", (0 until spans.count).none { spans.start(it) in lineStarts })
        assertTrue("三引号跨行接上", p.contains("多行 🙂" to Tok.STRING))
        assertTrue(p.contains("def" to Tok.KEYWORD))
        assertTrue(p.contains("42" to Tok.NUMBER))
        assertTrue(p.contains("# 注" to Tok.COMMENT))
        val note = out.indexOf("(Lines")
        assertTrue("最后那一句不上色", (0 until spans.count).none { spans.end(it) > note })
    }

    @Test
    fun diffSidesCarryTheirOwnState() {
        // 删掉一行块注释的开头、加了一行普通代码：删的那边接下来是注释，新的那边不是
        val lines = listOf("/* 旧的开头", "let a = 1;", "中间 */", "let b = 2;")
        val sides = intArrayOf(ColorText.OLD, ColorText.NEW, ColorText.BOTH, ColorText.BOTH)
        val s = ColorText.diffLines(CodeLanguages.find("rust")!!, lines, sides)
        assertEquals(listOf("/* 旧的开头" to Tok.COMMENT), spansText(lines[0], s[0]))
        assertEquals("let" to Tok.KEYWORD, spansText(lines[1], s[1]).first())
        // 不变的行画新的那一边：新文件里没有那个块注释
        assertTrue(spansText(lines[2], s[2]).none { it.second == Tok.COMMENT })
        assertEquals("let" to Tok.KEYWORD, spansText(lines[3], s[3]).first())
    }
}
