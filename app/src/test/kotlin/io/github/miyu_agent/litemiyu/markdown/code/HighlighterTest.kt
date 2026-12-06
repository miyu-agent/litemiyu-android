package io.github.miyu_agent.litemiyu.markdown.code

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 代码着色（[Highlighter]）：前一半照终端 `crates/lm2-ui/src/markdown/code/tests.rs` 一条一条搬（同样的代码、同样的期望），
 * 后一半是手机上多的：引号的转义、跨行、中文和表情、很长的一行、各种语言。
 */
class HighlighterTest {
    @Test
    fun everyLanguageInTheTableIsFoundByEveryName() {
        assertEquals("同终端 code.json 的 23 条", 23, CodeLanguages.all.size)
        for (l in CodeLanguages.all) for (n in l.names) assertEquals(n, l, CodeLanguages.find(n))
        // 大小写、两头的空白、围栏上写的别的东西不碍事
        assertEquals("rust", CodeLanguages.find(" Rust ").toString())
        for (alias in listOf("js", "javascript", "sh", "bash", "shell", "zsh", "py", "python3", "ts", "tsx", "kt", "kotlin", "rs", "yml", "yaml", "golang", "c++", "jsonc")) {
            assertNotNull(alias, CodeLanguages.find(alias))
        }
        assertNull(CodeLanguages.find(null))
        assertNull(CodeLanguages.find(""))
        assertNull(CodeLanguages.find("text"))
        assertNull(CodeLanguages.find("没登记的"))
    }

    @Test
    fun keywordsFunctionsStringsNumbersComments() {
        val p = pieces("""def norm(x): return "a\"b" + 0.5  # done""", "Py")
        assertEquals(Tok.KEYWORD, p.kindOf("def"))
        assertEquals(Tok.FUNCTION, p.kindOf("norm"))
        assertEquals(Tok.STRING, p.kindOf("\"a\\\"b\""))
        assertEquals(Tok.NUMBER, p.kindOf("0.5"))
        assertEquals(Tok.COMMENT, p.kindOf("# done"))
    }

    @Test
    fun unknownLanguagesAreNotColoured() {
        val p = pieces("""![](~/Pictures/2026-05-22_16-14-31.png) "s" 42""", "没登记的")
        assertTrue(p.all { it.second == Tok.PLAIN })
        assertTrue(pieces("x = 42", "").all { it.second == Tok.PLAIN })
    }

    @Test
    fun rustTypesMacrosAttributesConstantsOperators() {
        val p = pieces("#[derive(Debug)]\nlet v: Vec<String> = vec![MAX_SIZE, 1]; // 注释\nfn f() -> i32 { true }", "rs")
        assertEquals("属性", Tok.MACRO, p.kindOf("#[derive(Debug)]"))
        assertEquals(Tok.KEYWORD, p.kindOf("let"))
        assertEquals("大写开头的", Tok.TYPE, p.kindOf("Vec"))
        assertEquals(Tok.TYPE, p.kindOf("String"))
        assertEquals("宏", Tok.MACRO, p.kindOf("vec!"))
        assertEquals("全大写", Tok.CONSTANT, p.kindOf("MAX_SIZE"))
        assertEquals(Tok.OPERATOR, p.kindOf("="))
        assertEquals(Tok.COMMENT, p.kindOf("// 注释"))
        assertEquals("内建类型", Tok.TYPE, p.kindOf("i32"))
        assertEquals(Tok.OPERATOR, p.kindOf("->"))
        assertEquals(Tok.CONSTANT, p.kindOf("true"))
    }

    @Test
    fun blockCommentsRunAcrossLines() {
        val p = pieces("/* 一\n二 */ let x", "rust")
        assertEquals(Tok.COMMENT, p.kindOf("/* 一"))
        assertEquals("接到下一行", Tok.COMMENT, p.kindOf("二 */"))
        assertEquals("注释完了照常认", Tok.KEYWORD, p.kindOf("let"))
        // 好几行的块注释，中间的行整行都是注释
        val k = pieces("/**\n * 中间 🙂 \"不是字符串\"\n */\nval x = 1", "kotlin")
        assertEquals(Tok.COMMENT, k.kindOf(" * 中间 🙂 \"不是字符串\""))
        assertEquals(Tok.COMMENT, k.kindOf(" */"))
        assertEquals(Tok.KEYWORD, k.kindOf("val"))
    }

    @Test
    fun pythonDecoratorsAndTripleQuotedStrings() {
        val p = pieces("@dataclass\nx = \"\"\"doc\nmore\"\"\" + None", "python")
        assertEquals(Tok.MACRO, p.kindOf("@dataclass"))
        assertEquals(Tok.STRING, p.kindOf("\"\"\"doc"))
        assertEquals("三引号跨行", Tok.STRING, p.kindOf("more\"\"\""))
        assertEquals(Tok.CONSTANT, p.kindOf("None"))
        // 单引号的三引号，中间好几行（中文、表情），收尾后接着认
        val q = pieces("s = '''第一行\n第二行 🎉 # 不是注释\n'''\nprint(s)", "py")
        assertEquals(Tok.STRING, q.kindOf("第二行 🎉 # 不是注释"))
        assertEquals(Tok.STRING, q.kindOf("'''"))
        assertEquals(Tok.FUNCTION, q.kindOf("print"))
    }

    @Test
    fun keysAreToldApartFromValues() {
        val j = pieces("""{"name": "x", "n": 1, "ok": true}""", "json")
        assertEquals(Tok.PROPERTY, j.kindOf("\"name\""))
        assertEquals(Tok.STRING, j.kindOf("\"x\""))
        assertEquals(Tok.PROPERTY, j.kindOf("\"n\""))
        assertEquals(Tok.CONSTANT, j.kindOf("true"))
        val y = pieces("key: value\n- item: 2", "yaml")
        assertEquals(Tok.PROPERTY, y.kindOf("key"))
        assertEquals(Tok.PROPERTY, y.kindOf("item"))
        val t = pieces("[server]\nport = 80", "toml")
        assertEquals("段", Tok.TYPE, t.kindOf("[server]"))
        assertEquals(Tok.PROPERTY, t.kindOf("port"))
        assertEquals(Tok.NUMBER, t.kindOf("80"))
        val c = pieces("a { color: red; }", "css")
        assertEquals(Tok.PROPERTY, c.kindOf("color"))
    }

    @Test
    fun shellVariablesAndFlags() {
        val p = pieces("rm \$HOME/tmp \${X} --force -v", "bash")
        assertEquals(Tok.MACRO, p.kindOf("\$HOME"))
        assertEquals(Tok.MACRO, p.kindOf("\${X}"))
        assertEquals(Tok.PARAMETER, p.kindOf("--force"))
        assertEquals(Tok.PARAMETER, p.kindOf("-v"))
        // 双引号里的变量会展开：单独着色；单引号里的不展开，照字符串。
        val q = pieces("""echo "hi ${'$'}USER, ${'$'}{HOME}!" 'no ${'$'}X'""", "bash")
        assertEquals(Tok.MACRO, q.kindOf("\$USER"))
        assertEquals(Tok.MACRO, q.kindOf("\${HOME}"))
        assertEquals(Tok.STRING, q.kindOf("\"hi "))
        assertEquals(Tok.STRING, q.kindOf("'no \$X'"))
    }

    @Test
    fun diffLinesAreAddedAndRemoved() {
        val p = pieces("--- a/x\n+++ b/x\n@@ -1 +1 @@\n-旧的\n+新的\n 不变", "diff")
        assertEquals(Tok.REMOVED, p.kindOf("-旧的"))
        assertEquals(Tok.ADDED, p.kindOf("+新的"))
        assertEquals(Tok.MACRO, p.kindOf("@@ -1 +1 @@"))
        assertEquals("文件头", Tok.MACRO, p.kindOf("--- a/x"))
        assertEquals(Tok.PLAIN, p.kindOf(" 不变"))
    }

    @Test
    fun htmlTagsAndAttributes() {
        val p = pieces("""<div class="a">x</div> <!-- 注 -->""", "html")
        assertEquals(Tok.KEYWORD, p.kindOf("div"))
        assertEquals(Tok.PROPERTY, p.kindOf("class"))
        assertEquals(Tok.STRING, p.kindOf("\"a\""))
        assertEquals(Tok.COMMENT, p.kindOf("<!-- 注 -->"))
    }

    @Test
    fun typescriptIsKnown() {
        val p = pieces("interface Foo { bar: string }", "ts")
        assertEquals(Tok.KEYWORD, p.kindOf("interface"))
        assertEquals(Tok.TYPE, p.kindOf("Foo"))
        assertEquals(Tok.TYPE, p.kindOf("string"))
    }

    @Test
    fun cPreprocessorDirectives() {
        val p = pieces("#include <stdio.h>\n  #define MAX 10", "c")
        assertEquals(Tok.MACRO, p.kindOf("#include"))
        assertEquals("前面有空白也认", Tok.MACRO, p.kindOf("#define"))
        assertEquals(Tok.CONSTANT, p.kindOf("MAX"))
    }

    // ---- 下面是手机上多测的 ----

    @Test
    fun escapedQuotesStayInsideTheString() {
        val js = pieces("""const s = 'it\'s' + "say \"hi\"" + `a ${'$'}{b} \` c`; // 完""", "js")
        assertEquals(Tok.STRING, js.kindOf("'it\\'s'"))
        assertEquals(Tok.STRING, js.kindOf("\"say \\\"hi\\\"\""))
        assertEquals("反引号里的转义", Tok.STRING, js.kindOf("`a \${b} \\` c`"))
        assertEquals(Tok.COMMENT, js.kindOf("// 完"))
        // 反斜杠在最后：字符串到行尾，不出界
        val tail = pieces("x = \"abc\\", "python")
        assertEquals(Tok.STRING, tail.kindOf("\"abc\\"))
        // 没收尾的字符串只到这一行，下一行照常
        val open = pieces("s = \"没收尾\nlet y = 2", "rust")
        assertEquals(Tok.STRING, open.kindOf("\"没收尾"))
        assertEquals(Tok.KEYWORD, open.kindOf("let"))
    }

    @Test
    fun chineseAndEmojiInNamesAndStrings() {
        val p = pieces("val 名字 = \"你好🙂世界\" // 说明 🎉\nfun 计算(数: Int) = 数 * 2", "kotlin")
        assertEquals(Tok.KEYWORD, p.kindOf("val"))
        assertEquals("中文的名字照名字认，不上色", Tok.PLAIN, p.kindOf(" 名字 "))
        assertEquals(Tok.STRING, p.kindOf("\"你好🙂世界\""))
        assertEquals(Tok.COMMENT, p.kindOf("// 说明 🎉"))
        assertEquals("中文的函数名", Tok.FUNCTION, p.kindOf("计算"))
        assertEquals(Tok.TYPE, p.kindOf("Int"))
        // 表情在代码里（不在字符串里）：原样，不丢字、不拆开
        val e = pieces("let 🚀 = 1;", "rust")
        assertTrue(e.joinToString("") { it.first } == "let 🚀 = 1;")
    }

    @Test
    fun aVeryLongLineIsLinear() {
        // 两万个字的一行（压成一行的 JSON），一万五千个键值对：分得完、分得对
        val sb = StringBuilder("{")
        repeat(1500) { sb.append("\"k$it\": \"值🙂$it\", ") }
        sb.append("\"end\": true}")
        val long = sb.toString()
        val t0 = System.nanoTime()
        val p = pieces(long, "json")
        val ms = (System.nanoTime() - t0) / 1e6
        assertEquals(Tok.PROPERTY, p.kindOf("\"k0\""))
        assertEquals(Tok.STRING, p.kindOf("\"值🙂1499\""))
        assertEquals(Tok.CONSTANT, p.kindOf("true"))
        assertTrue("一行 ${long.length} 个字分了 $ms 毫秒", ms < 2000)
        // 一行很多空格（找前后第一个不是空白的字）也不是平方的
        val spaces = "x" + " ".repeat(30000) + "= 1"
        assertEquals(Tok.NUMBER, pieces(spaces, "python").kindOf("1"))
    }

    @Test
    fun moreLanguages() {
        val go = pieces("func main() {\n\tfmt.Println(`raw`, nil)\n}", "go")
        assertEquals(Tok.KEYWORD, go.kindOf("func"))
        assertEquals(Tok.FUNCTION, go.kindOf("Println"))
        assertEquals(Tok.STRING, go.kindOf("`raw`"))
        assertEquals(Tok.CONSTANT, go.kindOf("nil"))
        val sql = pieces("select name from users where id = 1 -- 注释", "SQL")
        assertEquals("不分大小写的关键字", Tok.KEYWORD, sql.kindOf("select"))
        assertEquals(Tok.COMMENT, sql.kindOf("-- 注释"))
        val lua = pieces("--[[ 块\n注释 ]] local x = 1", "lua")
        assertEquals(Tok.COMMENT, lua.kindOf("注释 ]]"))
        assertEquals(Tok.KEYWORD, lua.kindOf("local"))
        val ps = pieces("Get-Item \$env:PATH -Force <# 块 #>", "ps1")
        assertEquals(Tok.PARAMETER, ps.kindOf("-Force"))
        assertEquals(Tok.COMMENT, ps.kindOf("<# 块 #>"))
        val docker = pieces("FROM alpine:3\nRUN apk add --no-cache curl # 装", "dockerfile")
        assertEquals(Tok.KEYWORD, docker.kindOf("FROM"))
        assertEquals(Tok.PARAMETER, docker.kindOf("--no-cache"))
        val make = pieces("all: \$(OBJ)\n\t\$(CC) -o \$@ # 编", "makefile")
        assertEquals(Tok.MACRO, make.kindOf("\$(OBJ)"))
        assertEquals(Tok.COMMENT, make.kindOf("# 编"))
        val cs = pieces("#region 甲\npublic class A { }", "cs")
        assertEquals(Tok.MACRO, cs.kindOf("#region"))
        assertEquals(Tok.KEYWORD, cs.kindOf("class"))
        val rb = pieces("def hi(name) = puts \"hi #{name}\" # 注", "rb")
        assertEquals(Tok.KEYWORD, rb.kindOf("def"))
        assertEquals(Tok.COMMENT, rb.kindOf("# 注"))
        val php = pieces("<?php \$a = \"x \$b\"; // 注", "php")
        assertEquals(Tok.MACRO, php.kindOf("\$a"))
        val swift = pieces("let x: Int = 1 // 注", "swift")
        assertEquals(Tok.KEYWORD, swift.kindOf("let"))
        val java = pieces("@Override public void run() { }", "java")
        assertEquals(Tok.MACRO, java.kindOf("@Override"))
        assertEquals(Tok.FUNCTION, java.kindOf("run"))
    }

    @Test
    fun hashIsACommentOnlyAfterSpace() {
        val p = pieces("echo a#b # 真注释", "sh")
        assertEquals(Tok.COMMENT, p.kindOf("# 真注释"))
        assertTrue("a#b 不是注释", p.none { it.second == Tok.COMMENT && it.first.contains("a#b") })
    }
}
