package io.github.miyu_agent.litemiyu.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameMillis
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine

/**
 * 一直在动的小动画（流光、呼吸、转圈、三个球、在想的窗口往下追）共用的一块表。
 *
 * 为什么共用、为什么不跟着每一帧走（真机 vivo Y78t 上量的，h32）：屏幕上只要有一处在每帧动，整个窗口每一帧都要走一遍
 * 「记录 → 渲染线程重画整屏 → 交换缓冲」，一帧的固定开销在这台手机上约 10 毫秒的 CPU，60 帧就是大半个核。动画各走各的表时，
 * 几个 20 帧的动画错开了也会凑成每秒 60 帧；共用一块表，屏幕上不管有几处在动，每秒都只多出 [FPS] 帧。
 *
 * - 动画的值只在画的那一步（`drawWithContent`、`graphicsLayer { }` 的 lambda）里读 [millis]：每一拍只让这几小块重画，不重组、不重排。
 * - 有人在用（[Use]）、并且页面在前台（STARTED）时才走；没人用、切到后台、屏幕灭了都停，一帧都不画。
 * - 表在走的时候，别的会让这一页重画的小变化（时间线在进行的那一段新来的字、走表的秒数、运行状态行换词和用时）也跟着拍子交（[atBeat]）：
 *   和流光、呼吸落在同一帧，一拍只引起一次重画。不跟拍时它们各有各的时刻（Engine 每 50 毫秒交一次字、走表每秒一次），和表的 20 拍
 *   错开，帧数翻倍（帮手八十九在模拟器上照真模型的节奏量的：收着的思考 10 秒 389 帧，只等命令 224 帧）。
 */
@Stable
class AnimClock {
    private var users by mutableIntStateOf(0)
    private val now = mutableLongStateOf(0L)

    /** 这一拍的时间（毫秒，帧的时间）。只在画的那一步里读；在组合里要一个起点用 [peek]。 */
    val millis: Long get() = now.longValue

    /** 现在的时间，但不登记读（组合里取起点用：读了会让组合每一拍都重来）。 */
    fun peek(): Long = Snapshot.withoutReadObservation { now.longValue }

    internal fun acquire() { users++ }
    internal fun release() { users-- }

    /** [atBeat] 交来的事（表在走时留到下一拍）。只在主线程上用。 */
    private val queue = BeatQueue()

    /**
     * 跟着下一拍做 [action]：表在走时留到下一拍的那一帧里做（和流光、呼吸同一帧），同一个 [owner] 只留最后交来的那一件；表停着时马上做。
     * 只在主线程上调。
     */
    fun atBeat(owner: Any, action: () -> Unit) = queue.post(owner, action)

    /** 走表：有人用、在前台时每 [FPS] 分之一秒走一拍（对齐到屏幕的帧）；不然睡着。 */
    suspend fun run(lifecycle: Lifecycle) {
        combine(snapshotFlow { users > 0 }, lifecycle.currentStateFlow) { used, state -> used && state.isAtLeast(Lifecycle.State.STARTED) }
            .collectLatest { on ->
                if (!on) return@collectLatest
                queue.start()
                try {
                    // 下一拍该在哪一帧（帧的时间，毫秒）：照拍子排，不照上一拍实际落在哪一帧往后推。原来「睡 42 毫秒再等下一帧」在 60、120 Hz 上
                    // 正好 50 毫秒一拍，在 90 Hz 上落成 44.4 毫秒一拍（每秒 22.5 拍）；照拍子排，什么刷新率平均都是每秒 [FPS] 拍（帮手一百一十六）
                    var due = -1L
                    var frame = 0L
                    while (true) {
                        withFrameMillis {
                            frame = it
                            if (BeatQueue.isDue(it, due)) {
                                now.longValue = it
                                queue.beat()
                                due = BeatQueue.nextDue(it, due)
                            }
                        }
                        // 睡到下一拍前一点再等帧；早到了（这一帧离该走的那一拍还差半帧以上）就再等一帧。只拿帧的时间算（帧的时间
                        // 不一定和 System.nanoTime 是一种钟：第一版拿两种钟相减，表几乎不走）
                        val wait = due - frame - BeatQueue.EARLY_MS
                        if (wait > 0) delay(wait)
                    }
                } finally {
                    // 表停了（没人用、到后台）：留着的马上做，不扣着
                    queue.stop()
                }
            }
    }

    companion object {
        /**
         * 每秒走几拍（h32 真机上量的，运行状态行在扫、别的不动时整个进程的 CPU：60 拍 67%、30 拍 42%、20 拍 31%）：取 20，
         * 流光一趟 1.6～3 秒、转圈一圈 0.9 秒，每拍挪得不多，看着仍然是连着的。
         */
        const val FPS = 20
    }
}

/** 对话页提供的那一块表（[rememberAnimClock]）；外面没有提供的地方用自己的一块。 */
val LocalAnimClock = compositionLocalOf<AnimClock?> { null }

/** 页面这一层建一块表，跟着页面的生命周期走。 */
@Composable
fun rememberAnimClock(): AnimClock {
    val clock = remember { AnimClock() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(clock, lifecycle) { clock.run(lifecycle) }
    return clock
}

/**
 * 一个会一直变的值，变了以后跟着表的拍子才让读它的地方重组（[AnimClock.atBeat]；表停着时马上）。交回的是「该看一眼了」的记号，
 * 值本身在重组时直接读 [StateFlow.value]（读到的总是最新的，不会比别处的新数据旧）。
 */
@Composable
fun StateFlow<*>.beats(): State<Any?> {
    val clock = LocalAnimClock.current
    val seen = remember(this) { mutableStateOf<Any?>(value, referentialEqualityPolicy()) }
    LaunchedEffect(this, clock) {
        collect { v -> if (clock == null) seen.value = v else clock.atBeat(seen) { seen.value = v } }
    }
    return seen
}

/** 这一处要动：登记在用（离开组合时自动退出），交回表。 */
@Composable
fun animClock(): AnimClock {
    val clock = LocalAnimClock.current ?: rememberAnimClock()
    DisposableEffect(clock) {
        clock.acquire()
        onDispose { clock.release() }
    }
    return clock
}
