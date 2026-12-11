package io.github.miyu_agent.litemiyu.platform

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 检查更新要记下来的几样（应用自己的 SharedPreferences，[PrefsUpdateStore]；单元测试用内存里的）。时间都是墙上的毫秒。 */
interface UpdateStore {
    /** 「自动检查更新」开关，默认开。 */
    var auto: Boolean

    /** 上次查成的时间（自动、手动都算）。 */
    var lastCheck: Long

    /** 上次自动查没查成的时间。 */
    var lastFail: Long

    /** 上次关掉提示（不是跳过）的时间：之后 24 小时里不自动查、不再弹。 */
    var closedAt: Long

    /** 点过「跳过此版本」的版本号。 */
    var skipped: String?

    /** 查到的、比现在新的那一版：重开应用时提示还在，关掉了清空。 */
    var found: Release?
}

/**
 * 检查更新（docs/02 第三十六节）：向 GitHub 要这个项目最新的正式版（[fetch] 交回回答的原文，没要到是 null），比现在的版本（[current]）
 * 新就给一条提示（[offer]）。自动查每天最多一次（[UpdateRules.due]）；手动查（设置的「关于」里的「检查更新」）不管时间、开关，
 * 结果在 [manual]。提示可以关掉（当天不再弹，过 24 小时下次查到照样提示）、跳过这个版本（以后不再自动提示它，更新的版本照样提示；
 * 手动查照样说，能取消跳过）。只要一个地址，不带任何个人的东西；不下载安装包，「下载」交给浏览器。
 */
class UpdateCheck(
    private val store: UpdateStore,
    private val current: () -> String,
    private val now: () -> Long,
    private val abis: List<String>,
    private val fetch: suspend () -> String?,
) {
    private val _auto = MutableStateFlow(store.auto)
    val auto: StateFlow<Boolean> = _auto.asStateFlow()

    private val _offer = MutableStateFlow(store.found?.let(::offerOf))
    val offer: StateFlow<UpdateOffer?> = _offer.asStateFlow()

    private val _manual = MutableStateFlow(ManualCheck.IDLE)
    val manual: StateFlow<ManualCheck> = _manual.asStateFlow()

    // 同一时刻只要一次（回到前台和点按钮撞在一起时）；只在主线程上读写
    private var busy = false

    /** 存着的那一版还比现在新才提示（装上了新版的不再提示）。 */
    private fun offerOf(r: Release): UpdateOffer? =
        if (AppVersion.newer(r.version, current())) UpdateOffer(r, store.skipped?.let { AppVersion.same(it, r.version) } == true) else null

    /** 存的东西在外面改过（debug 包临时换现在的版本，[PrefsUpdateStore.debugVersion]）：重读开关和查到的那一版。 */
    fun reload() {
        _auto.value = store.auto
        _offer.value = store.found?.let(::offerOf)
    }

    fun setAuto(on: Boolean) {
        store.auto = on
        _auto.value = on
    }

    /** 回到前台时调：该查（[UpdateRules.due]）就查一次。真去要了交回 true。查不成的不出声，过一会儿再试。 */
    suspend fun autoCheck(): Boolean {
        val t = now()
        if (busy || !UpdateRules.due(store.auto, t, store.lastCheck, store.lastFail, store.closedAt)) return false
        busy = true
        try {
            val release = fetch()?.let { UpdateRules.parseLatest(it, abis) }
            if (release == null) {
                store.lastFail = now()
                return true
            }
            took(release)
        } finally {
            busy = false
        }
        return true
    }

    /** 设置里的「检查更新」：不管开关、不管今天查没查过。结果在 [manual]，有新版的同时出 [offer]（跳过的那一版也说）。 */
    suspend fun checkNow() {
        if (busy) return
        busy = true
        _manual.value = ManualCheck.CHECKING
        try {
            val release = fetch()?.let { UpdateRules.parseLatest(it, abis) }
            _manual.value = when {
                release == null -> ManualCheck.FAILED
                took(release) != null -> ManualCheck.FOUND
                else -> ManualCheck.LATEST
            }
        } catch (e: CancellationException) {
            // 查的时候离开了设置页（页面的协程被取消）：不算失败，下次进来照平常
            _manual.value = ManualCheck.IDLE
            throw e
        } finally {
            busy = false
        }
    }

    /** 查成了：记下时间；比现在新的记下来、出提示（跳过的那一版标成跳过），不比现在新的清掉。 */
    private fun took(release: Release): UpdateOffer? {
        store.lastCheck = now()
        val offer = offerOf(release)
        store.found = if (offer != null) release else null
        _offer.value = offer
        return offer
    }

    /** 设置页离开时调：手动查的结果不留到下次进来。 */
    fun resetManual() {
        if (_manual.value != ManualCheck.CHECKING) _manual.value = ManualCheck.IDLE
    }

    /** 关掉提示（不是跳过）：当天不再弹；过 24 小时下次查到同一个版本照样提示。 */
    fun close() {
        store.closedAt = now()
        store.found = null
        _offer.value = null
        if (_manual.value == ManualCheck.FOUND) _manual.value = ManualCheck.IDLE
    }

    /** 跳过这一版：以后自动查到它不再提示（手动查照样说）。更新的版本不受影响。 */
    fun skip() {
        val o = _offer.value ?: return
        store.skipped = o.release.version
        _offer.value = o.copy(skipped = true)
    }

    /** 取消跳过：这一版照常提示。 */
    fun unskip() {
        store.skipped = null
        _offer.value = _offer.value?.copy(skipped = false)
    }
}
