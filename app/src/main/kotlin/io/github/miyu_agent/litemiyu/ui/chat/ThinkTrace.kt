package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import kotlin.math.roundToInt

/**
 * 量「闪」用的逐帧记录（只在 [MotionTrace] 开着时，debug 包里量的时候；docs/02 第十一节第 12 条）：在想的那一步的头那一行和下面的窗口，
 * 每一样各自在不在组合里（[Part.inst]：只在第一次组合时取一个新编号，编号变了就是被拆掉重建了）、这一帧画出来的样子（呼吸的透明度、
 * 流光的相位、淡入在不在走、着色器建了几次）、在屏幕上的位置。列表每一帧记一行 `TH …`（[line]）。同一时刻只有一步在想，所以不分步。
 */
internal object ThinkTrace {
    private var next = 0

    /** 一样东西：组合编号（-1 是不在组合里）、位置。 */
    class Part {
        var inst = -1
        var coords: LayoutCoordinates? = null
        fun y(): Int = coords?.takeIf { it.isAttached }?.positionInRoot()?.y?.roundToInt() ?: -1
    }

    val step = Part()
    val row = Part()
    val name = Part()
    val icon = Part()
    val window = Part()

    /** 画的那一步记下的值（上一次画的）。 */
    @Volatile var breathe = -1f
    @Volatile var phase = -1f
    @Volatile var fading = false
    @Volatile var shaders = 0
    @Volatile var nameDraws = 0
    @Volatile var winPos = -1f
    @Volatile var winGoal = -1f
    @Volatile var winH = -1

    fun any(): Boolean = step.inst >= 0 || window.inst >= 0

    fun line(): String =
        "TH inst=${step.inst}/${row.inst}/${name.inst}/${icon.inst}/${window.inst} y=${row.y()} ny=${name.y()} wy=${window.y()} " +
            "a=${"%.3f".format(breathe)} ph=${"%.3f".format(phase)} fade=${if (fading) 1 else 0} sh=$shaders dr=$nameDraws " +
            "win=${winPos.roundToInt()}/${winGoal.roundToInt()}/$winH"

    internal fun take(): Int = ++next
}

/** 记下 [part] 在不在组合里、在哪（只在量的时候；关着时原样交回）。 */
@Composable
internal fun Modifier.traceThink(part: ThinkTrace.Part, on: Boolean = true): Modifier {
    if (!MotionTrace.on || !on) return this
    val inst = remember { ThinkTrace.take() }
    DisposableEffect(part, inst) {
        part.inst = inst
        onDispose {
            if (part.inst == inst) {
                part.inst = -1
                part.coords = null
            }
        }
    }
    return onPlaced { if (part.inst == inst) part.coords = it }
}
