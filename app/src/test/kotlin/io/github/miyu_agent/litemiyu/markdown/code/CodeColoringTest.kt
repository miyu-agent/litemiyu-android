package io.github.miyu_agent.litemiyu.markdown.code

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 跟着流式长的代码块（[CodeColoring]、[CodeColorings]）：一段一段喂和整块一次喂结果一样；写完的行不重分；交出去的快照不变。
 */
class CodeColoringTest {
    @After
    fun clean() = CodeColorings.clear()

    private val sample = """
        |/* 开头的块注释
        |   第二行 🙂 */
        |fn main() {
        |    let s = "字符串 \"转义\" 🎉";
        |    let raw = r"不认 raw";
        |    println!("{}", s); // 行尾注释
        |    /* 又一个
        |    跨两行的 */ let n = 0x1F;
        |}
        |""".trimMargin()

    private val python = "@deco\ndef f(x):\n    \"\"\"文档\n    🙂 第二行\n    \"\"\"\n    return x + 1  # 注\n"

    /** 照 [code] 的每一个切点（每次多一个字），一段一段喂，和整块喂的比。 */
    private fun everyPrefixMatches(code: String, lang: String) {
        val l = CodeLanguages.find(lang)!!
        val grow = CodeColoring(l)
        for (n in 0..code.length) {
            val part = code.substring(0, n)
            val got = piecesOf(grow.update(part))
            val whole = piecesOf(CodeColoring(l).update(part))
            assertEquals("喂到第 $n 个字", whole, got)
        }
    }

    @Test
    fun feedingCharByCharEqualsFeedingWhole() {
        everyPrefixMatches(sample, "rust")
        everyPrefixMatches(python, "python")
        everyPrefixMatches("<div class=\"a\">\n<!-- 注\n释 -->\n</div>", "html")
    }

    @Test
    fun feedingInChunksEqualsWhole() {
        val l = CodeLanguages.find("rust")!!
        val big = (1..300).joinToString("\n") { k -> if (k % 7 == 0) "/* 第 $k 行\n 还在注释里 */ let x$k = \"串 🙂 $k\";" else "    let v$k = f($k); // 第 $k 行" }
        for (chunk in listOf(1, 5, 12, 97, 1000)) {
            val grow = CodeColoring(l)
            var at = 0
            var last: Colored? = null
            while (at < big.length) {
                at = minOf(big.length, at + chunk)
                last = grow.update(big.substring(0, at))
            }
            assertEquals("每次 $chunk 个字", piecesOf(CodeColoring(l).update(big)), piecesOf(last!!))
        }
    }

    @Test
    fun snapshotsHandedOutNeverChange() {
        val l = CodeLanguages.find("python")!!
        val c = CodeColoring(l)
        val first = c.update("x = 1\ny = \"\"\"开")
        val before = piecesOf(first)
        c.update("x = 1\ny = \"\"\"开头\n还在字符串里\n\"\"\"\nz = 2")
        c.update("完全不一样的 = 3")
        assertEquals("后来的更新不改前面交出去的", before, piecesOf(first))
    }

    @Test
    fun sameTextGivesTheSameSnapshot() {
        val l = CodeLanguages.find("kotlin")!!
        val a = CodeColorings.of(l, "val a = 1\nval b = 2")
        assertSame("同一块再画不重分", a, CodeColorings.of(l, "val a = 1\nval b = 2"))
        val longer = CodeColorings.of(l, "val a = 1\nval b = 2\nval c = 3")
        assertNotSame(a, longer)
        assertEquals(3, longer.lineCount)
    }

    @Test
    fun growingBlockContinuesFromItsLastLine() {
        val l = CodeLanguages.find("kotlin")!!
        val lines = (1..2000).map { "    val x$it = \"第 $it 行 🙂\" // 注释 $it" }
        val text = StringBuilder()
        var ms = 0.0
        for ((k, line) in lines.withIndex()) {
            text.append(line)
            val t0 = System.nanoTime()
            val c = CodeColorings.of(l, text.toString())
            if (k > 1500) ms += (System.nanoTime() - t0) / 1e6
            assertEquals(k + 1, c.lineCount)
            text.append('\n')
        }
        // 后五百次每次只分新的一行：平均每次远小于整块分一遍
        val t0 = System.nanoTime()
        val whole = CodeColoring(l).update(text.toString())
        val wholeMs = (System.nanoTime() - t0) / 1e6
        println("两千行（${text.length} 个字）：接着分平均 ${"%.3f".format(ms / 499)} 毫秒一次，整块分一遍 ${"%.1f".format(wholeMs)} 毫秒")
        assertTrue("接着分 ${ms / 499} 毫秒一次，整块 $wholeMs 毫秒", ms / 499 < wholeMs / 4 + 0.5)
        assertEquals(piecesOf(whole), piecesOf(CodeColorings.of(l, text.toString())))
    }

    @Test
    fun aDifferentBlockStartsOver() {
        val l = CodeLanguages.find("rust")!!
        val a = CodeColorings.of(l, "/* 没收尾的注释\nlet x = 1")
        assertEquals(Tok.COMMENT, piecesOf(a).kindOf("let x = 1"))
        // 另一块（开头不一样）：从头分，不接着上一块的注释
        val b = CodeColorings.of(l, "let y = 2\nlet x = 1")
        assertEquals(Tok.KEYWORD, piecesOf(b).kindOf("let"))
        assertTrue(piecesOf(b).none { it.second == Tok.COMMENT })
    }

    @Test
    fun cacheKeepsAtMostMaxBlocks() {
        val l = CodeLanguages.find("go")!!
        val first = CodeColorings.of(l, "package a0\nvar x = 0")
        repeat(CodeColorings.MAX + 4) { CodeColorings.of(l, "package b$it\nvar x = $it") }
        assertNotSame("最早的那块挤出去了", first, CodeColorings.of(l, "package a0\nvar x = 0"))
    }
}
