package io.github.miyu_agent.litemiyu.platform

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 繁体中文的资源是照现在的简体和修正表生成的（docs/04-多语言.md「繁体怎么生成」）：重跑 `tools/gen-zh-hant.sh --check`，和仓库里的不一样就红
 * （改了简体的字、修正表，没重跑生成）。机器上没有 opencc 时这一条跳过（脚本退出 3）。
 */
class ZhHantGeneratedTest {
    @Test
    fun traditionalChineseIsGeneratedFromTheCurrentSimplified() {
        val script = File("../tools/gen-zh-hant.sh")
        val p = ProcessBuilder("sh", script.path, "--check").redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        assertEquals("gen-zh-hant.sh --check 没在两分钟里做完", true, p.waitFor(120, TimeUnit.SECONDS))
        assumeTrue("没有 opencc，跳过：$out", p.exitValue() != 3)
        assertEquals(out, 0, p.exitValue())
    }
}
