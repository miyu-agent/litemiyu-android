package io.github.miyu_agent.litemiyu.ui.chat

import android.util.Log
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import io.github.miyu_agent.litemiyu.BuildConfig

/**
 * 量过渡用的日志（只在 debug 包里、只在量的时候开）：`adb shell setprop log.tag.LmMotion DEBUG` 打开，`… INFO` 关掉，打开对话页时读一次。
 * 打开以后：每一个一次性的过渡开始、停下各记一行（谁、动的是什么），对话页每一帧记一行（[Follower] 的状态、列表里每一行在哪、
 * 输入区的上沿、这一帧有哪几个过渡在走）。用来核对同一时刻没有两个过渡在动同一个东西（docs/02 第十一节）。
 * 关着时什么都不做（每一处先看 [on]）。
 */
object MotionTrace {
    private const val TAG = "LmMotion"

    @Volatile
    var on: Boolean = false
        private set

    private val running = LinkedHashMap<String, String>()

    /** 输入区（运行状态行、提示条、输入框那一叠）的上沿在屏幕上的位置（像素）。 */
    @Volatile
    var dockTop: Float = Float.NaN

    /** 输入框上面那一叠的高（像素）：提示条那一层 + 运行状态行那一叠。和 [dockTop] 一起看，键盘自己动的那一份不算在里面。 */
    @Volatile
    var bannerHeight: Int = 0

    @Volatile
    var pulseHeight: Int = 0

    fun refresh() {
        on = BuildConfig.DEBUG && Log.isLoggable(TAG, Log.DEBUG)
    }

    /** 一个过渡开始（[what] 是它动的属性）、停下。 */
    fun start(name: String, what: String) {
        if (!on) return
        synchronized(running) { if (running.put(name, what) == null) Log.d(TAG, "start $name [$what] t=${System.nanoTime() / 1_000_000}") }
    }

    fun stop(name: String) {
        if (!on) return
        synchronized(running) { if (running.remove(name) != null) Log.d(TAG, "stop $name t=${System.nanoTime() / 1_000_000}") }
    }

    /** 这一帧在走的过渡：「名字[属性]」用逗号接起来。 */
    fun active(): String = synchronized(running) { running.entries.joinToString(",") { "${it.key}[${it.value}]" } }

    /** 点到了一样东西、它的动作要做了（[what] 是哪一样）：量各个小东西点得到的范围时看这一行，不靠读界面（帮手九十七）。 */
    fun tap(what: String) {
        if (on) Log.d(TAG, "TAP $what t=${System.nanoTime() / 1_000_000}")
    }

    /** 一行日志：字只在开着时才拼（关着时一帧都不白分配，release 包里也是这些调用）。 */
    inline fun frame(line: () -> String) {
        if (on) log(line())
    }

    fun log(line: String) {
        Log.d(TAG, line)
    }
}

/** 一个 AnimatedVisibility 的过渡在走的时候记进 [MotionTrace]（只在量的时候）。 */
@Composable
fun TraceTransition(name: String, what: String, state: MutableTransitionState<Boolean>) {
    if (!MotionTrace.on) return
    LaunchedEffect(state, name) {
        snapshotFlow { state.isIdle }.collect { idle -> if (idle) MotionTrace.stop(name) else MotionTrace.start(name, what) }
    }
}
