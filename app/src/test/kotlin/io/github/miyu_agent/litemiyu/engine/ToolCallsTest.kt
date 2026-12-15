package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** 一条 shell 命令是不是只在调 `litemiyu tool …`（[ToolCalls]）：例子逐条照终端 `lm2-ui/src/ui/timeline/calls/tests.rs`。 */
class ToolCallsTest {
    private fun only(calls: Int) = ToolCalls.Shape(calls, only = true)
    private fun mixed(calls: Int) = ToolCalls.Shape(calls, only = false)

    @Test
    fun aHeredocPatchIsOneCallAndItsBodyIsSkipped() {
        // 正文里有 `rm`、`$(…)`、`;`、引号不配对，都不当命令读。
        val command = "\"\$LITEMIYU_BIN\" tool apply_patch <<'EOF'\n*** Begin Patch\n*** Add File: a.sh\n+rm -rf x; echo \$(date) 'half\n*** End Patch\nEOF"
        assertEquals(only(1), ToolCalls.shape(command))
        // `<<-`：结束那一行前面的制表符不算；CRLF 的行照样认得结束的词。
        assertEquals(only(1), ToolCalls.shape("litemiyu tool apply_patch <<-END\r\n\tbody 中文😀\r\n\tEND\r\necho done"))
    }

    @Test
    fun quietCommandsBetweenCallsKeepItToolOnly() {
        val command = "date; \"\$LITEMIYU_BIN\" tool jobs --action list 2>&1; echo \"== usage ==\"; \${LITEMIYU_BIN} tool session_usage 2>&1 >/dev/null && printf 'ok\\n'"
        assertEquals(only(2), ToolCalls.shape(command))
        assertEquals(only(1), ToolCalls.shape("cat <<EOF | /usr/bin/litemiyu tool apply_patch\nx\nEOF\n"))
        assertEquals(only(1), ToolCalls.shape("litemiyu tool view <<< a.png"))
        assertEquals(only(1), ToolCalls.shape("litemiyu tool apply_patch < p.diff"))
        assertEquals(only(1), ToolCalls.shape("litemiyu tool jobs \\\n  --action list # 看看\necho 完"))
    }

    @Test
    fun anythingElseMakesItMixed() {
        for ((command, calls) in listOf(
            "litemiyu tool jobs --action list; rm -f x" to 1,
            "rmdir d && \"\$LITEMIYU_BIN\" tool history" to 1,
            "litemiyu tool jobs --action list > out.txt" to 1,
            "litemiyu tool jobs --action list &>log" to 1,
            "litemiyu tool jobs --action list >&log" to 1,
            "litemiyu tool view \"\$(ls *.png)\"" to 1,
            "litemiyu tool view `ls`" to 1,
            "(litemiyu tool history)" to 1,
            "for f in a b; do litemiyu tool view \$f; done" to 0,
            "X=1 litemiyu tool history" to 0,
            "litemiyu tool history &" to 1,
            "cat notes.txt | litemiyu tool apply_patch" to 1,
            "echo hi | tee f.txt; litemiyu tool history" to 1,
        )) {
            assertEquals(command, mixed(calls), ToolCalls.shape(command))
        }
    }

    @Test
    fun queriesAreNotCalls() {
        for (command in listOf(
            "litemiyu tool list",
            "litemiyu tool search patch",
            "litemiyu tool",
            "litemiyu tool --help",
            "litemiyu tool apply_patch --help",
            "litemiyu tool agent -h; litemiyu tool history",
        )) {
            assertFalse(command, ToolCalls.shape(command).only)
        }
        assertEquals(mixed(0), ToolCalls.shape("echo hi; date"))
        assertEquals(mixed(0), ToolCalls.shape(""))
        assertEquals(mixed(0), ToolCalls.shape("cargo tool apply_patch"))
    }
}
