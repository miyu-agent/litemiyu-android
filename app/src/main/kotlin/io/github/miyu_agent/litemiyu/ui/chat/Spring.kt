package io.github.miyu_agent.litemiyu.ui.chat

import kotlin.math.abs
import kotlin.math.exp

/**
 * 追着一个会变的目标走一帧（miyu-web `lib/motion.js` 的 `spring`）：临界阻尼的弹簧，起步从现在的速度慢慢加上去、到了不越过，
 * 目标一阵一阵变也连成一条滑动，不在每一阵开头猛地一动。用的是精确解：帧长不同、走过同样的时间到的地方一样。
 * 离目标不到半个像素、也几乎不动了的直接到；[tauMs] 不是正的（移除了动画）直接到。
 *
 * 临界阻尼的弹簧从静止出发走向一个不动的目标是单调的、不越过；目标单调地变时跟出来的位置也单调（冲激响应 t·e^(−t/τ) 处处非负）。
 */
object Spring {
    /** 一帧以后的位置和速度（速度是像素每毫秒）。 */
    data class At(val pos: Float, val vel: Float) {
        val settled: Boolean get() = vel == 0f
    }

    fun step(pos: Float, vel: Float, to: Float, dtMs: Float, tauMs: Float): At {
        if (tauMs <= 0f || dtMs.isNaN()) return At(to, 0f)
        val w = 1f / tauMs
        val x = pos - to
        val k = exp(-w * dtMs)
        val p = to + (x + (vel + w * x) * dtMs) * k
        val v = (vel - w * (vel + w * x) * dtMs) * k
        return if (abs(p - to) < 0.5f && abs(v) * dtMs < 0.5f) At(to, 0f) else At(p, v)
    }
}
