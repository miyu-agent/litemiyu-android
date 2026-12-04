package io.github.miyu_agent.litemiyu.ui.settings

import io.github.miyu_agent.litemiyu.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 提示词存了、恢复了以后只说一遍（帮手五十一记的「恢复内置以后说明框和绿字同时在」）。 */
class PromptSavedLineTest {
    @Test
    fun builtinIsSaidOnceByTheBanner() {
        // 恢复了内置（或者存成了和内置一样的）：上面的说明框写着，下面不再写绿字
        assertNull(promptSavedLine(builtin = true))
        // 存了自己的：说明框不在，绿字写「已保存，新会话开始使用」
        assertEquals(R.string.prompt_saved, promptSavedLine(builtin = false))
    }
}
