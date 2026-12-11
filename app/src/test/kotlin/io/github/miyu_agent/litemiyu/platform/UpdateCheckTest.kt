package io.github.miyu_agent.litemiyu.platform

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 检查更新走一遍：自动查（每天最多一次、开关）、手动查、关掉提示、跳过此版本、取消跳过、出了更新的版本。
 * GitHub 的回答用录下来的样例（v2026.12.1），不联网；版本号、时间、存的东西都是假的。
 */
class UpdateCheckTest {
    private val day = UpdateRules.DAY_MS
    private val recorded = checkNotNull(javaClass.getResourceAsStream("/update/latest-v2026.12.1.json")).bufferedReader(Charsets.UTF_8).readText()

    private class Mem : UpdateStore {
        override var auto = true
        override var lastCheck = 0L
        override var lastFail = 0L
        override var closedAt = 0L
        override var skipped: String? = null
        override var found: Release? = null
    }

    private inner class Rig(var current: String = "2026.12.0", val store: Mem = Mem()) {
        var now = 1_000 * day
        var answer: String? = recorded
        var asked = 0
        fun check() = UpdateCheck(store, { current }, { now }, listOf("arm64-v8a")) {
            asked++
            answer
        }
    }

    @Test
    fun aNewerReleaseIsOfferedAndTheNextAutoCheckWaitsADay() = runTest {
        val rig = Rig()
        val u = rig.check()
        assertTrue(u.autoCheck())
        val offer = u.offer.value!!
        assertEquals("2026.12.1", offer.release.version)
        assertFalse(offer.skipped)
        assertTrue(UpdateRules.showInChat(u.offer.value, u.auto.value))
        // 同一天里再回到前台：不再去要
        rig.now += day - 1
        assertFalse(u.autoCheck())
        assertEquals(1, rig.asked)
        rig.now += 1
        assertTrue(u.autoCheck())
        assertEquals(2, rig.asked)
    }

    @Test
    fun theSameOrAnOlderReleaseIsNotOffered() = runTest {
        val rig = Rig(current = "2026.12.1")
        val u = rig.check()
        assertTrue(u.autoCheck())
        assertNull(u.offer.value)
        rig.current = "2026.12.2"
        rig.now += day
        assertTrue(u.autoCheck())
        assertNull(u.offer.value)
    }

    @Test
    fun switchedOffMeansNoAutoCheckButTheButtonStillWorks() = runTest {
        val rig = Rig()
        val u = rig.check()
        u.setAuto(false)
        assertFalse(rig.store.auto)
        assertFalse(u.autoCheck())
        assertEquals(0, rig.asked)
        u.checkNow()
        assertEquals(ManualCheck.FOUND, u.manual.value)
        assertEquals("2026.12.1", u.offer.value?.release?.version)
        // 自动检查关着时对话页上不出提示（设置页上照样看得到）
        assertFalse(UpdateRules.showInChat(u.offer.value, u.auto.value))
    }

    @Test
    fun aFailedCheckIsQuietAndRetriedAfterAnHour() = runTest {
        val rig = Rig()
        rig.answer = null
        val u = rig.check()
        assertTrue(u.autoCheck())
        assertNull(u.offer.value)
        assertEquals(ManualCheck.IDLE, u.manual.value)
        rig.now += 60_000
        assertFalse(u.autoCheck())
        rig.now += UpdateRules.RETRY_MS
        rig.answer = recorded
        assertTrue(u.autoCheck())
        assertNotNull(u.offer.value)
    }

    @Test
    fun manualCheckSaysUpToDateOrFailed() = runTest {
        val rig = Rig(current = "2026.12.1")
        val u = rig.check()
        u.checkNow()
        assertEquals(ManualCheck.LATEST, u.manual.value)
        rig.answer = "not json"
        u.checkNow()
        assertEquals(ManualCheck.FAILED, u.manual.value)
        // 手动查成了也算今天查过
        rig.answer = recorded
        u.checkNow()
        assertFalse(u.autoCheck())
    }

    @Test
    fun closingHidesTheOfferForTheDayAndItComesBackAtTheNextCheck() = runTest {
        val rig = Rig()
        val u = rig.check()
        u.autoCheck()
        u.close()
        assertNull(u.offer.value)
        // 重开应用（同一份存的东西）：当天不出
        rig.now += day - 1
        val again = rig.check()
        assertNull(again.offer.value)
        assertFalse(again.autoCheck())
        // 过了 24 小时下次查到，同一个版本照样提示
        rig.now += 1
        assertTrue(again.autoCheck())
        assertEquals("2026.12.1", again.offer.value?.release?.version)
        assertFalse(again.offer.value!!.skipped)
    }

    @Test
    fun anOfferSurvivesARestartUntilClosed() = runTest {
        val rig = Rig()
        rig.check().autoCheck()
        rig.now += 60_000
        val again = rig.check()
        assertEquals("2026.12.1", again.offer.value?.release?.version)
        // 装上了新版（现在的版本不比它旧）：不再提示
        rig.current = "2026.12.1"
        assertNull(rig.check().offer.value)
    }

    @Test
    fun skippingAVersionStopsAutoPromptsForItButNotForANewerOne() = runTest {
        val rig = Rig()
        val u = rig.check()
        u.autoCheck()
        u.skip()
        assertEquals("2026.12.1", rig.store.skipped)
        assertFalse(UpdateRules.showInChat(u.offer.value, u.auto.value))
        // 第二天、第三天自动查到的还是它：不提示；重开应用也不提示
        rig.now += day
        assertTrue(u.autoCheck())
        assertFalse(UpdateRules.showInChat(u.offer.value, u.auto.value))
        rig.now += day
        val again = rig.check()
        assertFalse(UpdateRules.showInChat(again.offer.value, again.auto.value))
        assertTrue(again.autoCheck())
        assertFalse(UpdateRules.showInChat(again.offer.value, again.auto.value))
        // 出了更新的版本：跳过的那个不影响它
        rig.answer = recorded.replace("2026.12.1", "2026.12.2")
        rig.now += day
        assertTrue(again.autoCheck())
        val offer = again.offer.value!!
        assertEquals("2026.12.2", offer.release.version)
        assertFalse(offer.skipped)
        assertTrue(UpdateRules.showInChat(offer, again.auto.value))
    }

    @Test
    fun manualCheckStillTellsAboutASkippedVersionAndCanUnskipIt() = runTest {
        val rig = Rig()
        val u = rig.check()
        u.autoCheck()
        u.skip()
        u.checkNow()
        assertEquals(ManualCheck.FOUND, u.manual.value)
        assertTrue(u.offer.value!!.skipped)
        u.unskip()
        assertNull(rig.store.skipped)
        assertFalse(u.offer.value!!.skipped)
        assertTrue(UpdateRules.showInChat(u.offer.value, u.auto.value))
    }

    @Test
    fun closingIsNotSkipping() = runTest {
        val rig = Rig()
        val u = rig.check()
        u.autoCheck()
        u.close()
        assertNull(rig.store.skipped)
        u.checkNow()
        assertFalse(u.offer.value!!.skipped)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun leavingTheSettingsPageWhileCheckingIsNotAFailure() = runTest {
        val gate = CompletableDeferred<String?>()
        val u = UpdateCheck(Mem(), { "2026.12.0" }, { 1_000 * day }, listOf("arm64-v8a")) { gate.await() }
        val job = launch { u.checkNow() }
        runCurrent()
        assertEquals(ManualCheck.CHECKING, u.manual.value)
        // 页面的协程被取消（离开了关于页）：下次进来照平常，不写「检查更新失败」
        job.cancel()
        runCurrent()
        assertEquals(ManualCheck.IDLE, u.manual.value)
        // 没卡住：还能再查
        u.resetManual()
        gate.complete(recorded)
        u.checkNow()
        assertEquals(ManualCheck.FOUND, u.manual.value)
    }
}
