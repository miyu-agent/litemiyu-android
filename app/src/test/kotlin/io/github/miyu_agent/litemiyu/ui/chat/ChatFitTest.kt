package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatFitTest {
    // 字体 1.0 时三行正文约 78dp（15sp × 1.72 × 3）
    private val d = 78.dp

    @Test
    fun withoutAttachmentsATinyRegionGivesTheStackNothing() {
        // 横屏键盘开着：输入框上面只有 49dp，列表至少留三行，那一叠是 0
        assertEquals(0.dp, ChatFit.stackMax(49.dp, d, false))
    }

    @Test
    fun anAttachmentRowKeepsItsHeightInATinyRegion() {
        assertEquals(49.dp, ChatFit.stackMax(49.dp, d, tray = true))
        // 区域够一行小图再多一点：那一叠至少是一行小图那么高
        assertTrue(ChatFit.stackMax(100.dp, d, tray = true) >= ChatFit.TRAY_SHORT)
    }

    @Test
    fun aRoomyRegionIsUnchangedByAttachments() {
        val plain = ChatFit.stackMax(300.dp, d, false)
        assertTrue(plain > ChatFit.TRAY_SHORT)
        assertEquals(plain, ChatFit.stackMax(300.dp, d, tray = true))
    }

    @Test
    fun theColumnNeverExceedsWhatTheRegionHas() {
        assertEquals(0.dp, ChatFit.stackMax(0.dp, d, tray = true))
    }
}
