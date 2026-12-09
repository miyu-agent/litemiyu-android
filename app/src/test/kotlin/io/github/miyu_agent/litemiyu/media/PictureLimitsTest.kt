package io.github.miyu_agent.litemiyu.media

import io.github.miyu_agent.litemiyu.acp.AgentCapabilities
import io.github.miyu_agent.litemiyu.acp.PictureLimits
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.engine.pictureLimits
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 核心收图的上限从握手里拿（`_meta.litemiyu.picture`），附上的图照它原样交还是自己缩、缩到哪一档（[AttachRules]）。 */
class PictureLimitsTest {
    /** 一个和现在的核心不一样的上限：应用里不许写死 5 MB、2000。 */
    private val odd = PictureLimits(3L * 1024 * 1024 + 512 * 1024, 1600)
    private val now = PictureLimits(5_242_880, 2000)

    @Test
    fun theLimitsComeFromTheHandshake() {
        val caps = AgentCapabilities.parse(
            JSONObject("""{"_meta":{"litemiyu":{"settings":1,"picture":{"maxBytes":3670016,"maxSide":1600},"rename":1}}}"""),
        )
        assertEquals(odd, caps.picture)
        assertEquals(odd, CoreStatus.Ready("litemiyu", "2026.12", picture = caps.picture).pictureLimits())
        // 旧核心没有这一格、还没握手、格子不全或者数不对：照 5 MB、2000 保守地办
        val old = AgentCapabilities.parse(JSONObject("""{"_meta":{"litemiyu":{"settings":1}}}"""))
        assertNull(old.picture)
        assertEquals(PictureLimits.OLD_CORE, CoreStatus.Ready("litemiyu", "old", picture = old.picture).pictureLimits())
        assertEquals(PictureLimits.OLD_CORE, CoreStatus.Starting.pictureLimits())
        assertEquals(now, PictureLimits.OLD_CORE)
        assertNull(PictureLimits.parse(JSONObject("""{"maxBytes":5242880}""")))
        assertNull(PictureLimits.parse(JSONObject("""{"maxBytes":0,"maxSide":2000}""")))
        assertNull(PictureLimits.parse(JSONObject("""{"maxBytes":"5 MB","maxSide":2000}""")))
    }

    @Test
    fun withinTheLimitsInAFormatTheCoreKnowsGoesAsItIs() {
        // 截图、小照片、表情包：原样交（只去掉说明）
        assertTrue(AttachRules.passThrough("image/png", 900_000, 1080, 1920, 0, now))
        assertTrue(AttachRules.passThrough("image/jpeg", now.maxBytes, 2000, 2000, 1, now))
        assertTrue(AttachRules.passThrough("image/gif", 300_000, 480, 480, 0, now))
        assertTrue(AttachRules.passThrough("image/webp", 80_000, 512, 512, 0, now))
        // 大小查不到（-1，写完再看）的也先试
        assertTrue(AttachRules.passThrough("image/jpeg", -1, 640, 480, 1, now))
        // 手机拍的 12 MP 照片：边长超了，自己缩
        assertFalse(AttachRules.passThrough("image/jpeg", 3_500_000, 4000, 3000, 1, now))
        // 大小超了一个字节、一边多一个像素
        assertFalse(AttachRules.passThrough("image/jpeg", now.maxBytes + 1, 1000, 1000, 1, now))
        assertFalse(AttachRules.passThrough("image/png", 1024, 2001, 10, 0, now))
        assertFalse(AttachRules.passThrough("image/png", 1024, 10, 2001, 0, now))
        // 转过方向的（核心不转）：转正再编
        assertFalse(AttachRules.passThrough("image/jpeg", 900_000, 1600, 1200, 6, now))
        assertFalse(AttachRules.passThrough("image/jpeg", 900_000, 1600, 1200, 3, now))
        // 核心不认的格式（HEIC、BMP）：转成 JPEG、PNG
        assertFalse(AttachRules.passThrough("image/heif", 1024, 100, 100, 0, now))
        assertFalse(AttachRules.passThrough("image/bmp", 1024, 100, 100, 0, now))
        assertFalse(AttachRules.passThrough(null, 1024, 100, 100, 0, now))
        // 照握手给的上限，不照别的数
        assertTrue(AttachRules.passThrough("image/png", odd.maxBytes, 1600, 1600, 0, odd))
        assertFalse(AttachRules.passThrough("image/png", odd.maxBytes + 1, 1600, 1600, 0, odd))
        assertFalse(AttachRules.passThrough("image/png", 1024, 1601, 1600, 0, odd))
    }

    @Test
    fun theLadderTriesQualityThenSidesDownToTheFloor() {
        assertEquals(
            listOf(
                AttachRules.Rung(2000, 85), AttachRules.Rung(2000, 70), AttachRules.Rung(1500, 70), AttachRules.Rung(1125, 70),
            ),
            AttachRules.rungs(png = false, maxSide = 2000),
        )
        // PNG 无损：只缩边长
        assertEquals(listOf(2000, 1500, 1125), AttachRules.rungs(png = true, maxSide = 2000).map { it.side })
        // 每一档都不比下限小，第一档照上限
        for (side in listOf(1600, 3000, 8000)) {
            val r = AttachRules.rungs(png = false, maxSide = side)
            assertEquals(side, r.first().side)
            assertTrue(r.all { it.side >= AttachRules.MIN_SIDE })
            assertTrue(r.last().side * 3 / 4 < AttachRules.MIN_SIDE)
        }
        // 上限比下限还小：只在上限那一档试
        assertEquals(listOf(AttachRules.Rung(800, 85), AttachRules.Rung(800, 70)), AttachRules.rungs(png = false, maxSide = 800))
        assertEquals(listOf(800), AttachRules.rungs(png = true, maxSide = 800).map { it.side })
    }

    @Test
    fun theSizeLimitIsShownInMegabytes() {
        assertEquals("5", AttachRules.megabytes(5_242_880))
        assertEquals("3.5", AttachRules.megabytes(odd.maxBytes))
        assertEquals("20", AttachRules.megabytes(20L * 1024 * 1024))
        assertEquals("0.5", AttachRules.megabytes(512 * 1024))
    }
}
