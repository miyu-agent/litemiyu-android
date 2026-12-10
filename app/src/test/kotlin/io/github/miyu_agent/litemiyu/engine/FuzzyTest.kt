package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 模糊搜索（[Fuzzy]）：终端 lm2-ui `fuzzy/tests.rs`、`fuzzy/tests/long.rs`（核心 db049de）一条条搬过来的，断言和数一样；
 * 最后几条是这里加的（和终端对过的例子、码点和 UTF-16 的换算、只筛不排）。
 */
class FuzzyTest {
    private fun hit(query: String, vararg fields: String) = Fuzzy.score(query, fields.toList()) != null
    private fun score(query: String, vararg fields: String) = Fuzzy.score(query, fields.toList())
    private fun gt(a: Long?, b: Long?) = a != null && (b == null || a > b)

    // ---- tests.rs ----

    @Test
    fun closer_and_word_start_matches_rank_first_and_ties_keep_their_order() {
        val all = listOf("openai/gpt-4o", "anthropic/claude-opus-4", "opus-mini", "deepseek/opus")
        val got = Fuzzy.rank("opus", all) { listOf(it) }
        assertEquals("开头就是", "opus-mini", got[0])
        assertFalse("o、p、u、s 照先后对不上的拿掉", got.contains("openai/gpt-4o"))
        assertEquals("空的原样", listOf("b", "a"), Fuzzy.rank("", listOf("b", "a")) { listOf(it) })
        assertTrue("挨着的比散着的分高", gt(score("flash", "deepseek-v4.1-flash"), score("flash", "f-l-a-s-h")))
    }

    @Test
    fun marks_point_at_the_matched_letters_in_each_field() {
        assertEquals(listOf(0, 1, 2, 3), Fuzzy.marks("open", "opencode-zen/test"))
        assertEquals(listOf(0, 1, 7, 8), Fuzzy.marks("cl op", "Claude Opus 5.5"))
        assertTrue(Fuzzy.marks("zzz", "Claude").isEmpty())
        assertEquals(listOf(0, 1, 2, 3, 4, 10, 11, 12, 13, 14, 15, 16, 17), Fuzzy.marks("clinedeepseek", "clinepass/deepseek-v4"))
        assertTrue(Fuzzy.marks("", "anything").isEmpty())
    }

    @Test
    fun punctuation_in_what_is_typed_is_skipped() {
        val model = "claude-opus-5-5"
        for (typed in listOf("opus5.5", "OPUS 5-5", "opus55", "opus-5.5")) assertTrue(typed, hit(typed, model))
        assertTrue("只有标点的一段不算", hit("- .", "anything"))
        assertFalse("字母、数字照旧要对上", hit("opus5.6", model))
        assertTrue(gt(score("55", "x5-5"), score("55", "x5a5")))
        assertTrue(gt(score("flash", "deepseek-v4.1-flash"), score("flash", "f-l-a-s-h")))
    }

    @Test
    fun marks_skip_punctuation_and_word_starts_still_count() {
        assertEquals(listOf(7, 8, 9, 10, 12, 14), Fuzzy.marks("opus5.5", "claude-opus-5-5"))
        val ranked = Fuzzy.rank("opus55", listOf("xopusx55y", "claude-opus-5-5")) { listOf(it) }
        assertEquals("落在词头的排前面", "claude-opus-5-5", ranked[0])
    }

    // ---- tests/long.rs ----

    /** 一个确定的伪随机数（xorshift，同终端的测试；u64 的右移是不带符号的）。 */
    private class Seed(var v: Long) {
        fun next(): Long {
            v = v xor (v shl 13)
            v = v xor (v ushr 7)
            v = v xor (v shl 17)
            return v
        }

        fun below(n: Int): Int = java.lang.Long.remainderUnsigned(next(), n.toLong()).toInt()
    }

    /** `n` 个约 100 个字的字段：中文、字母、数字、表情、组合字符混着。 */
    private fun fields(n: Int): List<String> {
        val parts = listOf("改", "好", "链接", "src/main.rs", "错误", "👍🏽", "é", "deepseek", "v4.1", "日志", " ", "-")
        val seed = Seed(0x2545_f491_4f6c_dd1dL)
        return List(n) {
            val s = StringBuilder()
            while (s.codePointCount(0, s.length) < 100) s.append(parts[seed.below(parts.size)])
            s.toString()
        }
    }

    private fun letters(n: Int): String {
        val seed = Seed(-0x61c8_8646_80b5_83ebL) // 0x9e37_79b9_7f4a_7c15
        return String(CharArray(n) { ('a'.code + seed.below(26)).toChar() })
    }

    /** 一次要在这么久以内做完（终端是调试构建一秒；JVM 上同样一秒）。 */
    private val quickNanos = 1_000_000_000L

    @Test
    fun a_long_pasted_term_ranks_in_time() {
        val all = fields(50)
        val queries = listOf(letters(4000), "测试中文没有空格的一整段".repeat(300), "开头👍🏽" + "字".repeat(3000) + "é结尾")
        for (query in queries) {
            var t = System.nanoTime()
            val found = Fuzzy.rank(query, all) { listOf(it) }
            assertTrue("排一次要 ${(System.nanoTime() - t) / 1e6} ms（${query.codePointCount(0, query.length)} 个字）", System.nanoTime() - t < quickNanos)
            assertTrue("照先后对不上的长段对不上", found.isEmpty())
            t = System.nanoTime()
            for (field in all) assertTrue(Fuzzy.marks(query, field).isEmpty())
            assertTrue("标字要 ${(System.nanoTime() - t) / 1e6} ms", System.nanoTime() - t < quickNanos)
            t = System.nanoTime()
            assertNull(Fuzzy.score("deep $query seek", listOf("deepseek-v4.1-flash", "DeepSeek V4.1 Flash")))
            assertTrue("两个字段要 ${(System.nanoTime() - t) / 1e6} ms", System.nanoTime() - t < quickNanos)
        }
    }

    @Test
    fun a_long_term_written_in_order_still_matches() {
        val long = "开头👍🏽" + "中文的一句话".repeat(200) + "é结尾"
        val all = listOf("别的", long, "也不是")
        val t = System.nanoTime()
        val found = Fuzzy.rank(long, all) { listOf(it) }
        assertTrue(System.nanoTime() - t < quickNanos)
        assertEquals(listOf(long), found)
        val wanted = long.codePoints().filter { Character.isLetterOrDigit(it) }.count().toInt()
        assertEquals("照先后对上的字都标上", wanted, Fuzzy.marks(long, long).size)
    }

    @Test
    fun split_matching_is_unchanged_up_to_the_limit() {
        val chunks = (0 until 32).map { i -> "${('a'.code + i % 26).toChar()}${i % 10}" }
        val field = chunks.joinToString("-")
        val reversed = chunks.reversed().joinToString("")
        assertEquals(64, reversed.codePointCount(0, reversed.length))
        assertTrue("64 个字切开对得上", score(reversed, field) != null)
        assertTrue("切开对上的标出来", Fuzzy.marks(reversed, field).isNotEmpty())
        assertTrue(score("clinedeepseek", "clinepass/deepseek-v4.1-flash") != null)
    }

    @Test
    fun a_long_pasted_chinese_query_costs_at_most_linear_steps_per_item() {
        val seed = "今天下午把构建日志重新看了一遍，链接器报的错误是因为静态库的顺序不对，改完以后再跑一次测试"
        val fields = List(200) { i -> "第 $i 条：帮我看看这个报错，$seed" }
        val paragraph = "我们在发布之前需要确认所有平台的安装包都已经上传完成并且校验和一致否则用户下载以后会报错"
        val cps = paragraph.codePoints().toArray()
        for (t in listOf(250, 500, 1000)) {
            val query = StringBuilder().apply { for (k in 0 until t) appendCodePoint(cps[k % cps.size]) }.toString()
            Fuzzy.pieceSteps = 0
            Fuzzy.rank(query, fields) { listOf(it) }
            val steps = Fuzzy.pieceSteps
            assertTrue("搜索字 $t 个字：切截的内层走了 $steps 步", steps <= 200L * t * 64)
        }
    }

    // ---- 这里加的 ----

    /**
     * 和终端对过的例子：同一组模型名、同样打的字，排出来的先后和分（期望的数是把核心 db049de 的 `fuzzy.rs` 原样编成一个小程序跑出来的，
     * 帮手一百四十 2026-12-10，`h140/rustcheck/out.txt`）。
     */
    @Test
    fun theSameOrderAsTheTerminalForLongModelIds() {
        val models = listOf(
            "magpie/opencode-go/deepseek-v4.1-flash",
            "magpie/opencode-go/deepseek-v4.1-pro",
            "magpie/opencode-go/qwen3-coder-480b",
            "magpie/openrouter/anthropic/claude-opus-5-5",
            "deepseek/deepseek-chat",
        )
        assertEquals(
            listOf("magpie/opencode-go/deepseek-v4.1-flash"),
            Fuzzy.rank("dsflash", models) { listOf(it) },
        )
        assertEquals(listOf("magpie/openrouter/anthropic/claude-opus-5-5"), Fuzzy.rank("opus5.5", models) { listOf(it) })
        // 两段落在不同的地方；「v41」跳过标点
        assertEquals(
            listOf("magpie/opencode-go/deepseek-v4.1-flash", "magpie/opencode-go/deepseek-v4.1-pro"),
            Fuzzy.rank("go v41", models) { listOf(it) },
        )
        assertEquals(listOf(52L, null, null, null, null), models.map { Fuzzy.score("dsflash", listOf(it)) })
        assertEquals(listOf(null, null, null, 56L, null), models.map { Fuzzy.score("opus5.5", listOf(it)) })
        assertEquals(listOf(33L, 33L, null, null, null), models.map { Fuzzy.score("go v41", listOf(it)) })
        assertEquals(listOf(38L, 38L, null, null, 48L), models.map { Fuzzy.score("deep", listOf(it)) })
        assertEquals(
            listOf("deepseek/deepseek-chat", "magpie/opencode-go/deepseek-v4.1-flash", "magpie/opencode-go/deepseek-v4.1-pro"),
            Fuzzy.rank("deep", models) { listOf(it) },
        )
        assertEquals(emptyList<String>(), Fuzzy.rank("flash pro", models) { listOf(it) })
        assertEquals(listOf(null, null, null, null, 45L), models.map { Fuzzy.score("ds chat", listOf(it)) })
        // 名字里的中文、表情：表情不算要找的字，中文照先后
        val named = listOf("本机假模型🚀", "假的本机模型", "magpie")
        assertEquals(listOf("本机假模型🚀", "假的本机模型"), Fuzzy.rank("本机 模型🚀", named) { listOf(it) })
        assertEquals(listOf(33L, 22L, null), named.map { Fuzzy.score("本机 模型🚀", listOf(it)) })
        // 「İ」的小写是两个字（i 和一个附加符号），字段里只取第一个：对不上（同终端）
        assertTrue(Fuzzy.marks("İs", "is İs").isEmpty())
    }

    @Test
    fun marksAreCodePointsAndConvertToUtf16() {
        val field = "👍🏽deepseek"
        // 两个表情各占一个码点（两格 UTF-16）：d 是第 2 个码点、第 4 格
        assertEquals(listOf(2, 3), Fuzzy.marks("de", field))
        assertEquals(4, Fuzzy.utf16(field, 2))
        assertEquals("d", field.substring(Fuzzy.utf16(field, 2), Fuzzy.utf16(field, 3)))
    }

    @Test
    fun keepFiltersWithoutReordering() {
        val all = listOf("deepseek/opus", "opus-mini", "openai/gpt-4o")
        assertEquals(listOf("deepseek/opus", "opus-mini"), Fuzzy.keep("opus", all) { listOf(it) })
        assertEquals(all, Fuzzy.keep("", all) { listOf(it) })
    }

    @Test
    fun keyIgnoresCasePunctuationAndEmoji() {
        assertEquals("opus55", Fuzzy.key("Opus 5.5 🚀"))
        assertEquals("本机假模型", Fuzzy.key("本机-假模型🐱"))
        // 不换行的空格也算空白（Rust 的 White_Space）
        assertEquals(listOf(0, 1, 5, 6), Fuzzy.marks("ab fg", "abcdefg"))
    }
}
