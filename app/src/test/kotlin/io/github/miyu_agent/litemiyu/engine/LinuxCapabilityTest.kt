package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.ui.settings.linuxNeedsCore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 核心握手报了 `_meta.litemiyu.linux` 时设置「Linux 环境」页不再写「需要新的核心」（假对端报能力号）。 */
class LinuxCapabilityTest {
    @Test
    fun theNeedsCoreNoteGoesAwayWhenTheCoreReportsLinux() {
        EngineHarness().use { h ->
            h.extraCaps = mapOf("linux" to 1)
            h.open()
            val core = h.await("ready", read = { h.engine.core.value }) { it is CoreStatus.Ready }
            assertTrue((core as CoreStatus.Ready).linux)
            assertFalse(linuxNeedsCore(core))
        }
    }

    @Test
    fun anOldCoreStillNeedsTheNote() {
        EngineHarness().use { h ->
            h.open()
            val core = h.await("ready", read = { h.engine.core.value }) { it is CoreStatus.Ready }
            assertFalse((core as CoreStatus.Ready).linux)
            assertTrue(linuxNeedsCore(core))
        }
        // 核心还没起来、退出了：照样写
        assertTrue(linuxNeedsCore(CoreStatus.Starting))
    }
}
