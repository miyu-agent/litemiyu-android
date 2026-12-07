package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpClient
import io.github.miyu_agent.litemiyu.acp.DeleteAsk
import io.github.miyu_agent.litemiyu.acp.PresetFeature
import io.github.miyu_agent.litemiyu.acp.PresetTree
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.SettingItem
import io.github.miyu_agent.litemiyu.acp.SwitchHow
import io.github.miyu_agent.litemiyu.acp.UnexpectedResponseException
import io.github.miyu_agent.litemiyu.acp.createPreset
import io.github.miyu_agent.litemiyu.acp.deletePreset
import io.github.miyu_agent.litemiyu.acp.nameRefused
import io.github.miyu_agent.litemiyu.acp.presetGone
import io.github.miyu_agent.litemiyu.acp.presetTree
import io.github.miyu_agent.litemiyu.acp.renamePreset
import io.github.miyu_agent.litemiyu.acp.setPresetFeature
import io.github.miyu_agent.litemiyu.acp.togglePresetAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// 编辑预设（docs/01 第二十九节，docs/02 第三十节；照终端设置的预设页 `settings/presets.rs`、`presets/form.rs`、`presets/names.rs`）。
// 线程同 Engine：状态只在 scope 的那一条线程上改，页面调的方法马上返回。

/**
 * 填名字的窗（新建、改名）：[title] 是核心给的标题；[value] 是打开时填好的字（改名的是原名）；[base] 是新建时以哪个自带的为底（null 全开、`bare`
 * 全关）；[error] 是核心说名字不合格的话（写在窗里、窗不关）；[busy] 是交出去了在等核心回。
 */
data class NameForm(val title: String, val value: String = "", val base: String? = null, val error: String? = null, val busy: Boolean = false)

/** 写成了一次（新建、改名、删除、开关、全开全关）：[setting] 是核心回的「默认预设」那一项的新样子（有的话）。 */
internal typealias PresetsWritten = (setting: SettingItem?) -> Unit

/** 一次请求出错时给人看的：核心的话 [message]，或者应用认出来的 [failure]。 */
data class PresetProblem(val message: String? = null, val failure: LocalFailure? = null)

/** 一个预设那一页的状态。 */
data class PresetPage(
    /** 在看的预设的编号（改了名跟着换）。 */
    val id: String,
    val tree: PresetTree? = null,
    val loading: Boolean = false,
    /** 取不成、改不成的话（页面上面一条）。 */
    val problem: PresetProblem? = null,
    /** 核心说没有这个预设了（别处删了、改了名）：页面只写那一句，不留能点的东西。 */
    val gone: Boolean = false,
    /** 在办的那一项的编号（[ALL] 是全开全关、[RENAME]、[DELETE]）；在办的时候别的都点不了。 */
    val busy: String? = null,
    /** 改名的窗开着。 */
    val rename: NameForm? = null,
    /** 删除前问的那一句（核心给的标题、一句、两个按钮的字）。 */
    val delete: DeleteAsk? = null,
    /** 删掉了：页面回到列表。 */
    val deleted: Boolean = false,
) {
    companion object {
        const val ALL = "\u0000all"
        const val RENAME = "\u0000rename"
        const val DELETE = "\u0000delete"
    }
}

/** 请求出错时分成三种：名字不合格（写在窗里）、没有这个预设了、别的（页面上面一条）。 */
private sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Failed(val problem: PresetProblem, val name: Boolean = false, val gone: Boolean = false) : Outcome<Nothing>
}

private suspend fun <T> outcome(body: suspend () -> T): Outcome<T> = try {
    Outcome.Ok(body())
} catch (e: RpcException) {
    Outcome.Failed(PresetProblem(message = e.message.orEmpty()), name = e.nameRefused, gone = e.presetGone)
} catch (e: java.io.IOException) {
    Outcome.Failed(PresetProblem(failure = LocalFailure.CORE_GONE))
} catch (e: UnexpectedResponseException) {
    Outcome.Failed(PresetProblem(failure = LocalFailure.BAD_REPLY))
}

/**
 * 一个预设那一页（进页时取一次 `presets/tree`）：开关一项、全开全关照回答重画整页；改名、删除先问（核心给窗的标题、问的那一句），再照填的、选的发。
 * 每次写成了调 [written]（设置列表里「默认预设」那一项换成核心回的，回到对话页时空的会话换成新的）。
 */
class PresetPageHub internal constructor(
    private val scope: CoroutineScope,
    private val client: () -> AcpClient?,
    id: String,
    private val written: PresetsWritten,
) {
    private val _state = MutableStateFlow(PresetPage(id))
    val state: StateFlow<PresetPage> = _state.asStateFlow()

    private val _said = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** 写成了以后终端状态行那一句（新建、删除的弹一下）。 */
    val said: SharedFlow<String> = _said.asSharedFlow()

    private inline fun update(f: (PresetPage) -> PresetPage) {
        _state.value = f(_state.value)
    }

    private fun failed(f: Outcome.Failed) = update {
        it.copy(problem = f.problem, gone = it.gone || f.gone, tree = if (f.gone) null else it.tree)
    }

    /** 取一次（进页时、点了「重试」时）。 */
    fun load() {
        scope.launch {
            val now = _state.value
            if (now.loading || now.busy != null) return@launch
            val c = client() ?: return@launch update { it.copy(problem = PresetProblem(failure = LocalFailure.CORE_GONE)) }
            update { it.copy(loading = true, problem = null) }
            when (val o = outcome { c.presetTree(now.id) }) {
                is Outcome.Ok -> update { it.copy(loading = false, tree = o.value) }
                is Outcome.Failed -> {
                    update { it.copy(loading = false) }
                    failed(o)
                }
            }
        }
    }

    /** 点了一项：开关取反；已经没有的那一项从名单里去掉（发 `on: false`，核心不看）。 */
    fun toggle(f: PresetFeature) = change(f.id) { c, id -> c.setPresetFeature(id, f.id, if (f.missing) false else !f.on) }

    /** 全开全关（终端 `Ctrl+A`）。 */
    fun toggleAll() = change(PresetPage.ALL) { c, id -> c.togglePresetAll(id) }

    private fun change(what: String, call: suspend (AcpClient, String) -> PresetTree) {
        scope.launch {
            val now = _state.value
            if (now.busy != null || now.tree == null || now.tree.preset.builtin) return@launch
            val c = client() ?: return@launch
            update { it.copy(busy = what, problem = null) }
            val o = outcome { call(c, now.id) }
            update { it.copy(busy = null) }
            when (o) {
                is Outcome.Ok -> {
                    update { it.copy(tree = o.value) }
                    if (o.value.changed == true) written(null)
                }
                is Outcome.Failed -> failed(o)
            }
        }
    }

    /** 点了名字那一行：先问核心（自带的、没有的当场回错），开填名字的窗，填好原名。 */
    fun askRename() {
        scope.launch {
            val now = _state.value
            if (now.busy != null || now.tree?.preset?.builtin != false) return@launch
            val c = client() ?: return@launch
            update { it.copy(busy = PresetPage.RENAME, problem = null) }
            val o = outcome { c.renamePreset(now.id, null) }
            update { it.copy(busy = null) }
            when (o) {
                is Outcome.Ok -> o.value.ask?.let { a -> update { it.copy(rename = NameForm(a.title, a.value ?: now.id)) } }
                is Outcome.Failed -> failed(o)
            }
        }
    }

    /** 改名的窗里填好了：名字不合格的话写在窗里、窗留着；改成了换成新的编号、重取整页；和原名一样的什么都不写，关窗。 */
    fun rename(text: String) {
        scope.launch {
            val form = _state.value.rename ?: return@launch
            if (form.busy) return@launch
            val c = client() ?: return@launch
            val id = _state.value.id
            update { it.copy(rename = form.copy(busy = true, error = null)) }
            when (val o = outcome { c.renamePreset(id, text) }) {
                is Outcome.Ok -> {
                    val r = o.value
                    val to = r.preset?.id
                    update { it.copy(rename = null) }
                    if (r.done && to != null) {
                        written(r.setting)
                        update { it.copy(id = to) }
                        load()
                    }
                }
                is Outcome.Failed -> if (o.name) {
                    update { it.copy(rename = form.copy(busy = false, error = o.problem.message)) }
                } else {
                    update { it.copy(rename = null) }
                    failed(o)
                }
            }
        }
    }

    fun closeRename() {
        scope.launch { if (_state.value.rename?.busy != true) update { it.copy(rename = null) } }
    }

    /** 点了「删除」：先问（`how: "ask"`，核心给标题、那一句、两个按钮的字）；自带的、没有的当场回错。 */
    fun askDelete() {
        scope.launch {
            val now = _state.value
            if (now.busy != null || now.tree?.preset?.builtin != false) return@launch
            val c = client() ?: return@launch
            update { it.copy(busy = PresetPage.DELETE, problem = null) }
            val o = outcome { c.deletePreset(now.id, SwitchHow.ASK) }
            update { it.copy(busy = null) }
            when (o) {
                is Outcome.Ok -> o.value.ask?.let { a -> update { it.copy(delete = a) } }
                is Outcome.Failed -> failed(o)
            }
        }
    }

    /** 回答删除前问的：[yes] 是选了「删除」（发 `how: "now"`），否则什么都不发。 */
    fun answerDelete(yes: Boolean) {
        scope.launch {
            val now = _state.value
            if (now.delete == null || now.busy != null) return@launch
            update { it.copy(delete = null) }
            if (!yes) return@launch
            val c = client() ?: return@launch
            update { it.copy(busy = PresetPage.DELETE) }
            val o = outcome { c.deletePreset(now.id, SwitchHow.NOW) }
            update { it.copy(busy = null) }
            when (o) {
                is Outcome.Ok -> if (o.value.deleted) {
                    written(o.value.setting)
                    o.value.said?.let { _said.tryEmit(it) }
                    update { it.copy(deleted = true) }
                }
                is Outcome.Failed -> failed(o)
            }
        }
    }
}

/**
 * 预设列表上的「新建预设」（终端按 `a`）：先发不带名字的拿到填名字的窗的标题，开窗；换了以哪个为底（全开、全关）的再问一次标题（核心的标题照底写：
 * 「新建预设：名称」「基于「无功能」新建：名称」）；填好交给核心，名字不合格的话写在窗里、窗不关；建成了 [created] 交出新预设的编号（页面照终端
 * 打开它）。
 */
class PresetCreateHub internal constructor(
    private val scope: CoroutineScope,
    private val client: () -> AcpClient?,
    private val written: PresetsWritten,
) {
    private val _form = MutableStateFlow<NameForm?>(null)
    val form: StateFlow<NameForm?> = _form.asStateFlow()

    private val _problem = MutableStateFlow<PresetProblem?>(null)

    /** 开窗之前就出错了（配置读不懂、和核心之间断了）：列表上面一条。 */
    val problem: StateFlow<PresetProblem?> = _problem.asStateFlow()

    private val _created = MutableSharedFlow<Pair<String, String?>>(extraBufferCapacity = 4)

    /** 建成了：新预设的编号和终端状态行那一句。 */
    val created: SharedFlow<Pair<String, String?>> = _created.asSharedFlow()

    private var asking = false

    /** 点了「新建预设」，或者在开着的窗里换了底：问核心要标题。 */
    fun open(base: String? = null) {
        scope.launch {
            if (asking || _form.value?.busy == true) return@launch
            val c = client() ?: return@launch
            asking = true
            _problem.value = null
            val o = outcome { c.createPreset(null, base) }
            asking = false
            when (o) {
                // 换底时窗开着：只换标题和底，填的字在窗里留着
                is Outcome.Ok -> o.value.ask?.let { a -> _form.value = NameForm(a.title, base = base) }
                is Outcome.Failed -> {
                    _form.value = null
                    _problem.value = o.problem
                }
            }
        }
    }

    fun submit(text: String) {
        scope.launch {
            val form = _form.value ?: return@launch
            if (form.busy) return@launch
            val c = client() ?: return@launch
            _form.value = form.copy(value = text, busy = true, error = null)
            when (val o = outcome { c.createPreset(text, form.base) }) {
                is Outcome.Ok -> {
                    val r = o.value
                    val id = r.preset?.id
                    _form.value = null
                    if (r.done && id != null) {
                        written(r.setting)
                        _created.tryEmit(id to r.said)
                    }
                }
                is Outcome.Failed -> if (o.name) {
                    _form.value = form.copy(value = text, busy = false, error = o.problem.message)
                } else {
                    _form.value = null
                    _problem.value = o.problem
                }
            }
        }
    }

    fun close() {
        scope.launch { if (_form.value?.busy != true) _form.value = null }
    }
}
