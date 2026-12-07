package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpEvent
import io.github.miyu_agent.litemiyu.acp.PresetSwitch
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.SessionPreset
import io.github.miyu_agent.litemiyu.acp.SwitchHow
import io.github.miyu_agent.litemiyu.acp.UnexpectedResponseException
import io.github.miyu_agent.litemiyu.acp.switchPreset
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// Engine 里会话中换预设的那一半（docs/01 第二十六节，docs/02 第三十节；照终端 `/preset`：`app/presets.rs`、`presets/ask.rs`）。
// 和 Engine.kt 是一个东西，只是分开放；线程的规矩同 Engine：状态只在 scope 的那一条线程上改。

/**
 * 在办的一次换预设：会话 [sessionId] 要换成 [preset]（[default] 为真是同时设成默认，终端的回车）。[waiting] 为真是发出去的时候这个会话有一轮
 * 在跑：核心等这一轮结束才回（同终端排在在跑的那一轮后面），页面照它写「等这一轮结束」；[compacting] 为真是选了「压缩并切换」、在等压缩。
 */
data class PresetWork(val sessionId: String, val preset: String, val default: Boolean, val waiting: Boolean, val compacting: Boolean = false)

/** 核心说这个会话有可压缩的内容、要先问（终端 `/preset` 的框里问的那一句和三个选项，字是核心给的）。 */
data class PresetAsk(val sessionId: String, val preset: String, val default: Boolean, val text: String, val choices: List<String>)

/** 换预设以后要弹一下的话。 */
sealed interface PresetNote {
    /** 设成了默认预设（终端 `default_set_switched`「已切换并设为默认：名字」、`default_set`「默认预设：名字」）：[switched] 为真是同时换了这个会话。 */
    data class DefaultSet(val name: String, val switched: Boolean) : PresetNote

    /** 核心的话（没有这个预设、记默认没存成……）。 */
    data class Said(val text: String) : PresetNote

    /** 应用这头认出来的失败（和核心之间断了、回答的形状不对）。 */
    data class Local(val failure: LocalFailure) : PresetNote
}

/** 选了「压缩并切换」：这个会话的 `/compact` 那一轮结束以后（[sent] 为真才算发出去了）照压没压成决定换不换。 */
internal data class PresetPlan(val preset: String, val default: Boolean, val sent: Boolean)

/** 页面看的三样（放在 [Engine.presets]）。 */
class PresetFlows {
    internal val _work = MutableStateFlow<PresetWork?>(null)
    val work: StateFlow<PresetWork?> = _work.asStateFlow()
    internal val _ask = MutableStateFlow<PresetAsk?>(null)
    val ask: StateFlow<PresetAsk?> = _ask.asStateFlow()
    internal val _notes = MutableSharedFlow<PresetNote>(extraBufferCapacity = 8)
    val notes: SharedFlow<PresetNote> = _notes.asSharedFlow()

    /** 核心回了几次 `session/preset`（换成了、要先问、出错都算）：面板记下按的时候的数，变大了就收起。 */
    internal val _answered = MutableStateFlow(0)
    val answered: StateFlow<Int> = _answered.asStateFlow()

    /** 核心的能力号（握手的 `_meta.litemiyu.presets`；旧的核心 0）：1 起能列、能开会话时指定，2 起能在会话里换。 */
    @Volatile
    var version: Int = 0
        internal set
}

/**
 * 正在看的会话换成预设 [preset]（`/preset`、「这个会话」里选的）：[default] 为真同时设成默认（终端回车），假的只换这个会话（终端 `s`）。
 * [how] 是 [SwitchHow.ASK] 时核心照会话有没有可压缩的内容决定问不问（问的照 [PresetFlows.ask] 画三选一）。已经有一次在办的不接。
 */
fun Engine.switchPreset(preset: String, default: Boolean, how: SwitchHow = SwitchHow.ASK) {
    scope.launch {
        val id = view.id ?: return@launch
        switchPresetOf(id, preset, default, how)
    }
}

internal suspend fun Engine.switchPresetOf(id: String, preset: String, default: Boolean, how: SwitchHow) {
    val c = client ?: return
    val chat = chatOf(id) ?: return
    if (presets._work.value != null || presets.version < io.github.miyu_agent.litemiyu.acp.PresetsApi.SWITCH_VERSION) return
    presets._ask.value = null
    presets._work.value = PresetWork(id, preset, default, waiting = chat.session.running || chat.session.reverting)
    val answer = try {
        c.switchPreset(id, preset, default, how)
    } catch (e: RpcException) {
        presets._notes.tryEmit(PresetNote.Said(e.message.orEmpty()))
        null
    } catch (e: java.io.IOException) {
        presets._notes.tryEmit(PresetNote.Local(LocalFailure.CORE_GONE))
        null
    } catch (e: UnexpectedResponseException) {
        presets._notes.tryEmit(PresetNote.Local(LocalFailure.BAD_REPLY))
        null
    } finally {
        presets._work.value = null
        presets._answered.value++
    }
    when (answer) {
        null -> Unit
        is PresetSwitch.Ask -> presets._ask.value = PresetAsk(id, preset, default, answer.text, answer.choices)
        is PresetSwitch.Done -> presetDone(chat, answer)
    }
}

/** 换成了、或者选的就是现在用的：「这个会话」照回答换上（通知已经换过的不再动）；设了默认的照终端弹一句，记不成的弹核心的话。 */
private fun Engine.presetDone(chat: Chat, a: PresetSwitch.Done) {
    a.preset?.let { setPreset(chat, it) }
    val name = a.preset?.name
    when {
        a.defaultError != null -> presets._notes.tryEmit(PresetNote.Said(a.defaultError))
        a.default && name != null -> presets._notes.tryEmit(PresetNote.DefaultSet(name, a.changed))
    }
}

/**
 * 回答问的那一句（[PresetFlows.ask]）：第 0 项「确认」当场换；第 1 项「压缩并切换」先发 `/compact`，压成了再换（没压成的不换，同终端）；
 * 别的（「取消」、点外面）什么都不发，连默认预设也不改（同终端）。
 */
fun Engine.answerPresetAsk(choice: Int) {
    scope.launch {
        val ask = presets._ask.value ?: return@launch
        presets._ask.value = null
        when (choice) {
            0 -> switchPresetOf(ask.sessionId, ask.preset, ask.default, SwitchHow.NOW)
            1 -> compactThenSwitch(ask)
        }
    }
}

/** 「压缩并切换」：会话闲着的当场发 `/compact`；有一轮在跑（叫醒的一轮）的等它结束再发（[presetAfterTurn]）。 */
private suspend fun Engine.compactThenSwitch(ask: PresetAsk) {
    val chat = chatOf(ask.sessionId) ?: return
    val busy = chat.session.running || chat.session.reverting
    chat.presetPlan = PresetPlan(ask.preset, ask.default, sent = !busy)
    presets._work.value = PresetWork(ask.sessionId, ask.preset, ask.default, waiting = busy, compacting = true)
    if (!busy) sendCompact(chat)
}

private suspend fun Engine.sendCompact(chat: Chat) {
    chat.lastSlash = null
    startTurn(chat, COMPACT)
}

/**
 * 一轮结束了（[Engine.finishTurn]）：选了「压缩并切换」的会话，`/compact` 还没发的现在发；发了的照这一轮的结果（`notice.result` 是 `compacted`）
 * 当场换，没压成的不换（终端：压缩没成就不切换），页面上的「正在办」收掉。核心退出了的不再接着办。
 */
internal fun Engine.presetAfterTurn(chat: Chat, outcome: TurnOutcome) {
    val plan = chat.presetPlan ?: return
    val id = chat.id
    if (id == null || outcome == TurnOutcome.CoreExited) {
        chat.presetPlan = null
        presets._work.value = null
        return
    }
    if (!plan.sent) {
        chat.presetPlan = plan.copy(sent = true)
        presets._work.value = presets._work.value?.copy(waiting = false)
        scope.launch { sendCompact(chat) }
        return
    }
    chat.presetPlan = null
    val compacted = chat.lastSlash?.compacted == true
    presets._work.value = null
    if (compacted) scope.launch { switchPresetOf(id, plan.preset, plan.default, SwitchHow.NOW) }
}

/** 核心说这个会话换了预设（回答以前的那条通知）：「这个会话」里的预设换上，正文里画一行旁白（核心给的 `said`，终端 `Kind::Note`）。 */
internal fun Engine.presetChanged(event: AcpEvent.PresetChanged) {
    val chat = chatOf(event.sessionId) ?: return
    setPreset(chat, event.preset)
    event.said?.let { chat.transcript.compactionNote(NoticeKind.INFO, it) }
    if (chat === shown()) throttle.poke()
}

private fun Engine.setPreset(chat: Chat, p: SessionPreset) {
    if (chat.session.preset == p) return
    chat.session = chat.session.copy(preset = p)
    if (chat === shown()) throttle.poke()
}

private const val COMPACT = "/compact"
