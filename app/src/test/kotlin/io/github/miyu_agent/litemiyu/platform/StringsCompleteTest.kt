package io.github.miyu_agent.litemiyu.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 每一种语言的字和英文（`values`）的一一对得上（docs/04-多语言.md「检查怎么跑」）：多一条、少一条、占位符的个数和类型不一样都红。
 * 语言的资源目录和 [LanguageTable.APP] 那张表也一一对得上（加了目录没登记、登记了没目录都红）。
 */
class StringsCompleteTest {
    private val res = File("src/main/res")

    /** 一个条目：string 是一段字，plurals 是每个数量一段，string-array 是每一项一段。 */
    private class Entry(val kind: String, val texts: Map<String, String>)

    private fun load(dir: File): Map<String, Entry> {
        val out = LinkedHashMap<String, Entry>()
        val files = dir.listFiles { f -> f.name.endsWith(".xml") }.orEmpty().sortedBy { it.name }
        for (f in files) {
            val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }.newDocumentBuilder().parse(f)
            val root = doc.documentElement
            for (i in 0 until root.childNodes.length) {
                val e = root.childNodes.item(i) as? Element ?: continue
                if (e.getAttribute("translatable") == "false") continue
                val name = e.getAttribute("name")
                val texts = when (e.tagName) {
                    "string" -> mapOf("" to e.textContent)
                    "plurals" -> items(e).associate { it.getAttribute("quantity") to it.textContent }
                    "string-array" -> items(e).withIndex().associate { (k, it) -> "$k" to it.textContent }
                    else -> continue
                }
                assertTrue("${f.path}：$name 出现了两次", out.put("${e.tagName}:$name", Entry(e.tagName, texts)) == null)
            }
        }
        return out
    }

    private fun items(e: Element): List<Element> =
        (0 until e.childNodes.length).mapNotNull { e.childNodes.item(it) as? Element }.filter { it.tagName == "item" }

    /** 占位符：`%1$s`、`%d`、`%.1f`……照序号和类型记（不带序号的照出现的先后编号），`%%`、`%n` 不算。 */
    private fun placeholders(text: String): List<String> {
        var n = 0
        return Regex("""%(\d+\$)?[-#+ 0,(]*\d*(\.\d+)?([a-zA-Z%])""").findAll(text).mapNotNull { m ->
            val type = m.groupValues[3]
            if (type == "%" || type == "n") return@mapNotNull null
            n++
            "${m.groupValues[1].removeSuffix("$").ifEmpty { "$n" }}:${type.lowercase()}"
        }.sorted().toList()
    }

    private fun languageDirs(): List<File> =
        res.listFiles { f -> f.isDirectory && f.name.startsWith("values-") && f.listFiles { x -> x.name.startsWith("strings") }.orEmpty().isNotEmpty() }
            .orEmpty().sortedBy { it.name }

    @Test
    fun everyLanguageDirectoryIsInTheTable() {
        assertEquals(
            "资源目录和 LanguageTable.APP 对不上（加一种语言要两样都做）",
            LanguageTable.APP.map { it.res }.filter { it != "values" }.sorted(),
            languageDirs().map { it.name },
        )
        assertEquals("values", LanguageTable.APP.first { it.tag == LanguageTable.ENGLISH }.res)
    }

    @Test
    fun everyLanguageHasEveryStringWithTheSamePlaceholders() {
        val english = load(File(res, "values"))
        assertTrue(english.size > 100)
        val problems = mutableListOf<String>()
        for (dir in languageDirs()) {
            val other = load(dir)
            for (k in english.keys - other.keys) problems += "${dir.name} 少了 $k"
            for (k in other.keys - english.keys) problems += "${dir.name} 多了 $k（英文里没有）"
            for ((k, mine) in other) {
                val en = english[k] ?: continue
                if (en.kind == "plurals") {
                    // 各语言的数量分法不一样（中文只有 other）：数量要是英文也有的，占位符照英文的 other
                    val want = placeholders(en.texts["other"].orEmpty())
                    for ((q, t) in mine.texts) {
                        if (q !in setOf("zero", "one", "two", "few", "many", "other")) problems += "${dir.name} $k 的数量 $q 不认识"
                        if (placeholders(t) != want) problems += "${dir.name} $k#$q 的占位符 ${placeholders(t)}，英文是 $want"
                    }
                    if ("other" !in mine.texts) problems += "${dir.name} $k 没有 other"
                    continue
                }
                if (mine.texts.keys != en.texts.keys) problems += "${dir.name} $k 的项数 ${mine.texts.size}，英文是 ${en.texts.size}"
                for ((q, t) in mine.texts) {
                    val want = placeholders(en.texts[q].orEmpty())
                    if (placeholders(t) != want) problems += "${dir.name} $k${if (q.isEmpty()) "" else "[$q]"} 的占位符 ${placeholders(t)}，英文是 $want"
                }
            }
        }
        assertTrue(problems.joinToString("\n", prefix = "条目对不上：\n"), problems.isEmpty())
    }

    @Test
    fun placeholdersAreReadByIndexAndType() {
        assertEquals(listOf("1:s", "2:d"), placeholders("%2\$d 张图，%1\$s 里"))
        assertEquals(listOf("1:s", "2:d"), placeholders("%s 和 %d %% 🐧"))
        assertEquals(listOf("1:f"), placeholders("%1$.1f 秒"))
        assertEquals(emptyList<String>(), placeholders("100%% 完成，没有占位符"))
    }

    /**
     * 开头、末尾的空格 Android 编资源时会去掉（英文的「, 」变成「,」，删除确认框、删完那一句里几项挤在一起，帮手一百四十三在模拟器上看到的）：
     * 要留着的得用双引号括起来（`", "`）。没括的、开头末尾是空格的条目红。
     */
    @Test
    fun edgeSpacesAreQuoted() {
        val bad = mutableListOf<String>()
        for (dir in listOf(File(res, "values")) + languageDirs()) {
            for (f in dir.listFiles { x -> x.name.startsWith("strings") && x.name.endsWith(".xml") }.orEmpty()) {
                Regex("""<string name="([^"]+)"[^>]*>([^<]*)</string>""").findAll(f.readText()).forEach { m ->
                    val raw = m.groupValues[2]
                    val quoted = raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"")
                    if (!quoted && raw.isNotEmpty() && (raw.first() == ' ' || raw.last() == ' ')) bad += "${dir.name}/${f.name}：${m.groupValues[1]}"
                }
            }
        }
        assertEquals(emptyList<String>(), bad)
    }

    /**
     * 中文、繁体里中文和中文之间不空格（真机第二十一轮：删完那一句「已删除，并已清空 默认对话模型」，拼句子时照英文在占位前留了空格）。
     * 字面上的照原文查；[CHINESE_FILLED] 里的占位填的是中文的名字（几项默认模型、模型分级的名字），填进去以后再查一遍。
     * 填数字、时长、文件名、模型编号的占位两边空一格（「已省略 3 行」「删除模型 m1？」）是中文里通行的写法，不算。
     */
    @Test
    fun chineseHasNoSpaceBetweenChinese() {
        val cjk = Regex("""[\u3000-\u303f\u3400-\u9fff\uf900-\ufaff\uff00-\uffef][ \u00a0]+[\u3000-\u303f\u3400-\u9fff\uf900-\ufaff\uff00-\uffef]""")
        val bad = mutableListOf<String>()
        val zh = languageDirs().filter { "zh" in it.name }
        assertTrue(zh.size >= 2)
        for (dir in zh) {
            val all = load(dir)
            for ((k, e) in all) for (t in e.texts.values) {
                if (cjk.containsMatchIn(t)) bad += "${dir.name} $k：$t"
            }
            for (k in CHINESE_FILLED) {
                val t = all["string:$k"]?.texts?.get("") ?: run { bad += "${dir.name} 没有 $k"; continue }
                val shown = String.format(t, "默认对话模型、普通🙂")
                if (cjk.containsMatchIn(shown)) bad += "${dir.name} $k 填进中文以后：$shown"
            }
        }
        // 英文那一头照旧有空格（「cleared Default chat model」，不是贴在一起）
        val en = load(File(res, "values"))
        for (k in CHINESE_FILLED) {
            val shown = String.format(en["string:$k"]!!.texts.getValue(""), "Default chat model, Light")
            if (Regex("""[A-Za-z;,]Default""").containsMatchIn(shown)) bad += "values $k 英文少了空格：$shown"
        }
        assertEquals(emptyList<String>(), bad)
    }

    private companion object {
        /** 占位填的是中文名字的条目（删完那一句、删除的确认框、「恢复为……的值」）。 */
        val CHINESE_FILLED = listOf("deleted_cleared", "model_remove_used", "model_reset_text")
    }
}
