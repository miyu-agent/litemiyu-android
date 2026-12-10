package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpClient
import io.github.miyu_agent.litemiyu.acp.ModelChange
import io.github.miyu_agent.litemiyu.acp.NewProvider
import io.github.miyu_agent.litemiyu.acp.Patch
import io.github.miyu_agent.litemiyu.acp.Provider
import io.github.miyu_agent.litemiyu.acp.ProviderChange
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.Secret
import io.github.miyu_agent.litemiyu.acp.SettingsApi
import io.github.miyu_agent.litemiyu.acp.SettingItem
import io.github.miyu_agent.litemiyu.acp.SettingsException
import io.github.miyu_agent.litemiyu.acp.UnexpectedResponseException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 设置页的那一半 Engine：每个操作是约定（docs/01-设置扩展方法.md）里的一个方法，结果收进 [state]。
 * 应用不读写核心的配置和密钥文件，不自己判断哪一家能不能用，设置项的名字和说明用核心给的。
 *
 * 线程同 [Engine]：状态只在 [scope]（一条线程）上改，页面调的方法马上返回。同一时刻只跑一个操作（[SettingsState.busy]），
 * 跑着的时候再调的不接。联网的操作能取消（[cancel]：发 `$/cancel_request`）。
 *
 * 密钥只进不出：[add]、[update] 收的 [NewProvider]、[ProviderChange] 里的密钥是 [io.github.miyu_agent.litemiyu.acp.Secret]，
 * 只在发请求时取出来；这里不记它、不放进状态、日志里只写方法名和错误代号。
 */
class SettingsHub(
    private val scope: CoroutineScope,
    private val client: () -> AcpClient?,
    private val log: (String) -> Unit,
) {
    private val _state = MutableStateFlow(SettingsState())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    private var job: Job? = null

    /** 写过配置（加、改、删供应商，默认模型，设置项，提示词）：回到对话页时空的会话要换成新的（[Engine.backToChat]）。 */
    private var changed = false

    /**
     * 一次写设置的扩展方法成功了（或者联网的写被取消了：可能已经写进去了）。Engine 拿它把开着的会话记成「过期」：
     * 核心里开着的会话一直用它打开时读到的配置（[Engine.send] 发话以前先重接）。在 [scope] 的线程上调。
     */
    internal var onWritten: () -> Unit = {}

    /** 应用这头的失败给人看的话（核心退出了、核心的回答读不懂）：由应用照界面语言给（[LocalFailure]），不把英文的异常名给人看。 */
    var localText: (LocalFailure) -> String = { it.name }

    private inline fun update(f: (SettingsState) -> SettingsState) {
        _state.value = f(_state.value)
    }

    /**
     * 握手以后（Engine 调）：记下核心带不带设置扩展（[version]）、带不带模型这一层（[models]）、删除时自己连带清不清默认模型（[cleared]）；
     * 带设置扩展的话取一次供应商列表（首次引导要判断）。
     */
    internal fun connected(version: Int?, models: Int? = null, cleared: Int? = null) {
        job?.cancel()
        job = null
        update { SettingsState(supported = version != null && version >= 1, modelsVersion = models?.takeIf { it >= 1 }, coreClears = (cleared ?: 0) >= 1) }
        if (version != null && version >= 1) loadProviders()
    }

    /** 核心不在了：在跑的操作结束（它的请求会以连接断开收尾）。 */
    internal fun disconnected() {
        update { it.copy(supported = null) }
    }

    /** 读一回已有的供应商和默认模型（进「供应商和模型」时、改了以后）。不联网。 */
    fun loadProviders() = run(Op.LOAD, null) { api ->
        val list = api.providers()
        update { it.copy(providers = list) }
    }

    /** 读一般设置。 */
    fun loadItems() = run(Op.LOAD, null) { api ->
        val list = api.list()
        update { it.copy(items = list.items, itemsBroken = list.broken, ignored = list.ignored) }
    }

    /** 读提示词。 */
    fun loadPrompt() = run(Op.LOAD, null) { api ->
        val p = api.prompt()
        update { it.copy(prompt = p) }
    }

    /** 取能添加的供应商（没有缓存时联网；[refresh] 为真时一定联网）。取不到不算出错：状态是 [CatalogLoad.Failed]。 */
    fun loadCatalog(refresh: Boolean = false) = run(
        Op.CATALOG,
        null,
        // 人取消的（空字符串）回到没取的样子，下次进来再取。
        onFail = { msg -> update { it.copy(catalog = if (msg.isEmpty()) CatalogLoad.Idle else CatalogLoad.Failed(msg)) } },
    ) { api ->
        update { it.copy(catalog = CatalogLoad.Loading) }
        val c = api.catalog(refresh)
        update { it.copy(catalog = if (c.available) CatalogLoad.Loaded(c) else CatalogLoad.Failed(c.error.orEmpty())) }
    }

    /**
     * 加一家（联网）。[connect] 为真时（首次引导）：加上以后测试连接，通过了是 [Note.Connected]（默认的对话模型由人接着选，
     * 不替人定），没通过是 [Note.Tested]。
     */
    fun add(provider: NewProvider, connect: Boolean = false) = run(Op.ADD, null, write = true) { api ->
        // 能选的模型多了一家：回到对话页时正在看的会话当场重接（[consumeFactsChanged]），换模型的面板里就有它（没有默认模型、只剩「未设置模型」的
        // 会话从「添加供应商」那一步回来，不重接的话面板里还是什么都选不了）
        val p = api.add(provider).also { onWritten(); factsChanged = true }
        reloadQuietly(api)
        if (connect) connectTo(api, p) else update { it.copy(note = Note.Added(p)) }
    }

    /**
     * 首次引导里测试没通过以后再试一次（联网）：[key] 不是 null 时先换上新的密钥，再测试连接；结果同 [add] 的 connect。
     */
    fun connect(id: String, key: Secret?) = run(Op.TEST, id, write = true) { api ->
        val p = if (key != null) {
            update { it.copy(busy = Busy(Op.UPDATE, id)) }
            api.update(ProviderChange(id, key = Patch.Set(key))).also {
                onWritten()
                reloadQuietly(api)
            }
        } else {
            // 只有这一家的编号：从列表里找（界面上点「重试」时它一定在列表里）。
            _state.value.providers?.providers?.firstOrNull { it.id == id }
                ?: api.providers().providers.firstOrNull { it.id == id }
                ?: return@run update { it.copy(note = Note.Removed(id)) }
        }
        connectTo(api, p)
    }

    /**
     * 测试 [p] 的连接。通过了、这一家有能选的模型：[Note.Connected]，带着核心测试时用的那个模型（[ConnectionTest.model]，
     * 核心 4888a74 成功时也给 null），默认的对话模型由人在列表里选（docs/02 第七节第 5 条：不再替人直接定）。
     * 没通过、或者通过了却一个能选的模型都没有：[Note.Tested]。
     */
    private suspend fun connectTo(api: SettingsApi, p: Provider) {
        update { it.copy(busy = Busy(Op.TEST, p.id)) }
        val t = api.test(p.id, null)
        if (!t.ok) {
            update { it.copy(note = Note.Tested(p.id, t)) }
            return
        }
        // 测试会顺便存下取到的模型列表：重读一次，有能选的模型就用列表里最新的样子，没有再看加、改时核心回的那一份。
        reloadQuietly(api)
        val listed = _state.value.providers?.providers?.firstOrNull { it.id == p.id }
        val now = listOfNotNull(listed, p).firstOrNull { q -> q.models.any { it.selectable } }
        if (now == null) {
            update { it.copy(note = Note.Tested(p.id, t)) }
            return
        }
        update { it.copy(note = Note.Connected(now, t.model, t.detail)) }
    }

    /** 改一家（联网：改完重取模型列表）。 */
    fun update(change: ProviderChange) = run(Op.UPDATE, change.id, write = true) { api ->
        val p = api.update(change).also { onWritten() }
        reloadQuietly(api)
        update { it.copy(note = Note.Updated(p)) }
    }

    /** 重取这一家的模型列表（联网）。 */
    fun refreshModels(id: String) = run(Op.REFRESH, id, write = true) { api ->
        val p = api.refresh(id)
        reloadQuietly(api)
        update { it.copy(note = Note.Refreshed(p)) }
    }

    /** 测试连接（联网）。 */
    fun test(id: String) = run(Op.TEST, id, write = true) { api ->
        val t = api.test(id, null)
        // 测试会顺便存下取到的模型列表。
        reloadQuietly(api)
        update { it.copy(note = Note.Tested(id, t)) }
    }

    /**
     * 删一家。[forgetKey]：同时删掉保存的密钥（别家还在用的核心不删）。指着这一家的默认模型连带清掉（项目主人 2026-12-10：删了供应商，默认
     * 模型的配置还在）：能力号 `cleared` 的核心在同一次写里自己清，回答说清了哪几项（[Note.Removed.cleared]，docs/01 第三十三节）；旧核心不清，
     * 应用自己清默认的对话模型、看图模型（[clearStaleDefaults]）。
     */
    fun remove(id: String, forgetKey: Boolean) = run(Op.REMOVE, id, write = true) { api ->
        val before = _state.value.providers
        val said = api.remove(id, forgetKey)
        onWritten()
        // 正在看的会话用的可能就是这一家：回到对话页时当场重接，模型按钮马上写核心现在给的（「未设置模型」），不等下一句话
        factsChanged = true
        reloadQuietly(api)
        val cleared = if (_state.value.coreClears) said else clearStaleDefaults(api, before) { StaleDefaults.ofProvider(it, id) }
        update { it.copy(note = Note.Removed(id, cleared)) }
    }

    /**
     * 旧核心（没有能力号 `cleared`）删了一家、一个模型以后：默认的对话模型、看图模型还指着它的，调 `models/default` 给 null 清掉，交回清掉了的
     * 配置键（同核心的 `cleared`：`models.chat`、`models.vision`）。看的是删完重读的列表（读不到的照删以前的）。清不成的只记一笔、交回空的
     * （设置页照旧看得出它指着一家不存在的供应商、提示重新选）。
     */
    private suspend fun clearStaleDefaults(api: SettingsApi, before: io.github.miyu_agent.litemiyu.acp.ProviderList?, stale: (String) -> Boolean): List<String> {
        val now = _state.value.providers ?: before ?: return emptyList()
        val chat = if (now.chat?.let(stale) == true) Patch.Clear else Patch.Keep
        val vision = if (now.vision?.let(stale) == true) Patch.Clear else Patch.Keep
        if (chat == Patch.Keep && vision == Patch.Keep) return emptyList()
        quietly("models/default") { api.defaultModels(chat, vision) } ?: return emptyList()
        reloadQuietly(api)
        return listOfNotNull(Cleared.CHAT.takeIf { chat == Patch.Clear }, Cleared.VISION.takeIf { vision == Patch.Clear })
    }

    /** 设、清默认的对话模型和看图模型（`供应商/模型`）。 */
    fun setDefaults(chat: Patch<String> = Patch.Keep, vision: Patch<String> = Patch.Keep) =
        run(Op.DEFAULTS, null, write = true) { api ->
            api.defaultModels(chat, vision)
            onWritten()
            reloadQuietly(api)
        }

    /**
     * 会话里换了模型：同时记成以后新会话的默认对话模型（同终端 `/model`，lm2-ui `app/models.rs`：「手动换的也记成新会话的默认」）。
     * 不占「忙」、不算写过设置（开着的会话的配置没变，不用重接）；失败只记一笔。思考程度不跟着记（终端 `app/effort.rs`：`/effort`
     * 只管当前会话）。
     */
    fun chatDefaultQuietly(reference: String) {
        scope.launch {
            if (_state.value.supported != true) return@launch
            val api = client()?.settings ?: return@launch
            if (quietly("models/default") { api.defaultModels(chat = Patch.Set(reference)) } != null) reloadQuietly(api)
        }
    }

    /**
     * 给一家手动加一个模型（同终端按 `n`）。成了是 [Note.ModelSaved]（`added`）；核心拒绝的是 [Note.Failed]，带核心说不对的那一格。
     * 写进了配置：开着的会话算过期（下一句话以前重接，才用上新的资料）。
     */
    fun addModel(change: ModelChange) = run(Op.MODEL, modelTarget(change.provider, change.model), write = true) { api ->
        val p = api.addModel(change).also { onWritten(); factsChanged = true }
        reloadQuietly(api)
        update { it.copy(note = Note.ModelSaved(p, change.model, added = true)) }
    }

    /** 改一个模型给了的几项；[Patch.Clear] 是恢复成继承的（终端把一项清空）。结果同 [addModel]（不是 `added`）。 */
    fun updateModel(change: ModelChange) = run(Op.MODEL, modelTarget(change.provider, change.model), write = true) { api ->
        val p = api.updateModel(change).also { onWritten(); factsChanged = true }
        reloadQuietly(api)
        update { it.copy(note = Note.ModelSaved(p, change.model, added = false)) }
    }

    /** 删一个手动加的模型（界面只对手动加的给这个入口）。默认模型正好是它的，连带清掉（同 [remove]：新核心自己清，旧核心应用清）。 */
    fun removeModel(provider: String, model: String) = run(Op.MODEL, modelTarget(provider, model), write = true) { api ->
        val before = _state.value.providers
        val r = api.removeModel(provider, model).also { onWritten(); factsChanged = true }
        reloadQuietly(api)
        val cleared = if (_state.value.coreClears) r.cleared else clearStaleDefaults(api, before) { it == modelTarget(provider, model) }
        update { it.copy(note = Note.ModelRemoved(r.provider, model, cleared)) }
    }

    /** 改一项设置；[value] 是 null 时恢复默认。核心拒绝的记进 [SettingsState.rejected]。 */
    fun set(key: String, value: Any?) = run(
        Op.SETTING,
        key,
        write = true,
        onFail = { msg -> update { it.copy(rejected = it.rejected + (key to msg)) } },
    ) { api ->
        val item = api.set(key, value).also { onWritten() }
        update { s ->
            s.copy(items = s.items?.map { if (it.key == key) item else it }, rejected = s.rejected - key)
        }
    }

    /**
     * 一次改几项设置（首次引导里的用户身份）：一项一项交，都在这一个操作里（同一时刻只跑一个操作，分开调的话后面的不接）。
     * 核心拒绝的记进 [SettingsState.rejected]，别的照交。
     */
    fun setMany(values: Map<String, Any?>) = run(Op.SETTING, null, write = true) { api ->
        for ((key, value) in values) {
            try {
                val item = api.set(key, value).also { onWritten() }
                update { s -> s.copy(items = s.items?.map { if (it.key == key) item else it }, rejected = s.rejected - key) }
            } catch (e: RpcException) {
                log("settings set failed: ${e.code} ${(e as? SettingsException)?.reasonCode}")
                update { it.copy(rejected = it.rejected + (key to e.message.orEmpty())) }
            }
        }
    }

    /**
     * 编辑预设写成了一次（docs/01 第二十九节）：核心回了「默认预设」那一项的新样子（[setting]，新建、改名、删除的）就换上（不用再取一遍）；算写过配置
     * （回到对话页时空的会话换成新的，新会话才用改过的预设）。不把开着的会话记成过期：已经开着的会话照旧用它开时的那一份，重接也不会变。
     */
    fun presetsWritten(setting: SettingItem?) {
        scope.launch {
            changed = true
            if (setting != null) update { s -> s.copy(items = s.items?.map { if (it.key == setting.key) setting else it }, rejected = s.rejected - setting.key) }
        }
    }

    /** 存自己的提示词。 */
    fun savePrompt(text: String) = run(Op.PROMPT, null, write = true) { api ->
        val p = api.setPrompt(text).also { onWritten() }
        update { it.copy(prompt = p, note = Note.PromptSaved(reset = false)) }
    }

    /** 恢复内置的提示词。 */
    fun resetPrompt() = run(Op.PROMPT, null, write = true) { api ->
        val p = api.resetPrompt().also { onWritten() }
        update { it.copy(prompt = p, note = Note.PromptSaved(reset = true)) }
    }

    /** 取消在跑的联网操作（离开页面、按返回）。核心对取消了的请求回 -32800；已经写进配置的不撤回，所以重读一次列表。 */
    fun cancel() {
        scope.launch {
            val busy = _state.value.busy ?: return@launch
            if (!busy.op.network) return@launch
            job?.cancel()
        }
    }

    /**
     * 看过了上一个操作的结果。[keep] 认得的留着：删完退回上一页时，上一页还要写连带清掉了什么（删一家退回列表、删一个模型退回那一家，
     * [Note.Removed]、[Note.ModelRemoved]），离开的那一页不清它。
     */
    fun clearNote(keep: (Note) -> Boolean = { false }) {
        scope.launch { update { s -> if (s.note?.let(keep) == true) s else s.copy(note = null) } }
    }

    /** 看过了目录（离开添加的页面）：下次进来重新取（有缓存时核心不联网）。 */
    fun forgetCatalog() {
        scope.launch { if (_state.value.busy?.op != Op.CATALOG) update { it.copy(catalog = CatalogLoad.Idle) } }
    }

    /** 后台刷新模型资料的那一份（[refreshQuietly]）；同一时刻只跑一份。 */
    private var refreshing: Job? = null

    /**
     * 在后台刷新模型的资料（docs/01「模型的资料从哪来」「`providers/refresh` 的补充」）：进「供应商和模型」页（[ids] 是 null：
     * 列出来的每一家）、打开换模型的面板（当前会话用的那一家）时调。一家一家调 `_litemiyu/providers/refresh`，每家回来以后重读
     * 列表；全都做完、至少一家成了以后调 [after]。核心自己限次数（模型列表一分钟最多拉一次，目录过期了才取），所以每次进来都调。
     *
     * 失败不提示（只记日志）；不占「忙」，页面不因为它转圈、不被它挡住；不算写过配置（模型列表和目录是核心的缓存，开着的会话
     * 下一轮开始自己换上）。已经有一份在跑的，这次不接。
     */
    fun refreshQuietly(ids: List<String>? = null, after: suspend () -> Unit = {}) {
        scope.launch {
            if (_state.value.supported != true || refreshing?.isActive == true) return@launch
            val api = client()?.settings ?: return@launch
            refreshing = scope.launch {
                val list = ids ?: quietly("providers/list") { api.providers() }?.also { l -> update { it.copy(providers = l) } }
                    ?.providers?.map { it.id }.orEmpty()
                var any = false
                for (id in list) {
                    if (quietly("providers/refresh") { api.refresh(id) } != null) {
                        any = true
                        reloadQuietly(api)
                    }
                }
                if (any) after()
            }
        }
    }

    /** 跑一个后台的请求，出错只记日志、交回 null。 */
    private suspend fun <T> quietly(what: String, call: suspend () -> T): T? = try {
        call()
    } catch (e: RpcException) {
        log("$what failed quietly: ${e.code} ${(e as? SettingsException)?.reasonCode}")
        null
    } catch (e: java.io.IOException) {
        log("$what failed quietly: ${e.javaClass.simpleName}")
        null
    } catch (e: UnexpectedResponseException) {
        log("$what failed quietly: ${e.message}")
        null
    }

    /** 写过配置没有；问过就清掉。 */
    internal fun consumeChanged(): Boolean = changed.also { changed = false }

    /**
     * 改过模型的资料（加、改、删模型）、加了删了一家供应商：开着的会话看到的窗口、能不能看图、能选哪些模型（删的是它用的那一家时核心退回
     * 「未设置模型」）都可能变了，回到对话页时正在看的、闲着的会话当场重接
     * （[Engine.backToChat]），不等下一句话。别的设置照原来等发话以前重接。问过就清掉。
     */
    private var factsChanged = false

    internal fun consumeFactsChanged(): Boolean = factsChanged.also { factsChanged = false }

    /** 改完以后重读列表；读不到不影响这一步的结果。 */
    private suspend fun reloadQuietly(api: SettingsApi) {
        try {
            val list = api.providers()
            update { it.copy(providers = list) }
        } catch (e: RpcException) {
            log("providers/list failed: ${e.code}")
        } catch (e: java.io.IOException) {
            log("providers/list failed: ${e.javaClass.simpleName}")
        } catch (e: UnexpectedResponseException) {
            log("providers/list failed: ${e.message}")
        }
    }

    /**
     * 跑一个操作：没有核心、不带扩展、已有操作在跑时不跑。出错时 [onFail] 拿核心给人看的话（不给就记成 [Note.Failed]）。
     * [write] 的操作跑过（不论成没成）就算改过配置：联网的写在取消、超时以后也可能已经写进去了。
     * 人取消了的（[cancel]）：[onFail] 拿到空字符串，或者记成 [Note.Failed] 带 cancelled；再重读一次列表。
     */
    private fun run(
        op: Op,
        target: String?,
        write: Boolean = false,
        onFail: ((String) -> Unit)? = null,
        body: suspend (SettingsApi) -> Unit,
    ) {
        scope.launch {
            val s = _state.value
            if (s.supported != true) return@launch
            val api = client()?.settings ?: return@launch
            if (op == Op.LOAD) {
                // 只读、不联网的：不占「忙」，和别的操作一起跑也行。
                try {
                    body(api)
                } catch (e: RpcException) {
                    failed(op, target, e, e.message.orEmpty(), onFail)
                } catch (e: java.io.IOException) {
                    failed(op, target, e, localText(LocalFailure.CORE_GONE), onFail)
                } catch (e: UnexpectedResponseException) {
                    failed(op, target, e, localText(LocalFailure.BAD_REPLY), onFail)
                }
                return@launch
            }
            if (s.busy != null) return@launch
            update { it.copy(busy = Busy(op, target), note = null) }
            if (write) changed = true
            val me = scope.launch {
                try {
                    body(api)
                } catch (e: RpcException) {
                    failed(op, target, e, e.message.orEmpty(), onFail)
                } catch (e: java.io.IOException) {
                    // 和核心之间的管道断了（核心退出了）：英文的异常名不给人看
                    failed(op, target, e, localText(LocalFailure.CORE_GONE), onFail)
                } catch (e: UnexpectedResponseException) {
                    // 回答的形状不对。
                    failed(op, target, e, localText(LocalFailure.BAD_REPLY), onFail)
                }
            }
            job = me
            me.join()
            if (job === me) job = null
            if (me.isCancelled) {
                if (write) {
                    onWritten()
                    reloadQuietly(api)
                }
                if (onFail != null) onFail("") else update { it.copy(note = Note.Failed(op, target, "", cancelled = true)) }
            }
            update { it.copy(busy = null, opsDone = it.opsDone + 1) }
        }
    }

    private fun failed(op: Op, target: String?, e: Exception, message: String, onFail: ((String) -> Unit)?) {
        log("settings ${op.name.lowercase()} failed: ${(e as? RpcException)?.code} ${(e as? SettingsException)?.reasonCode ?: e.javaClass.simpleName}")
        // 哪一格不对：模型这一层、改一家供应商用（页面把话写在那一格下面）；别的操作照原来只记话
        val field = (e as? SettingsException)?.field?.takeIf { op == Op.MODEL || op == Op.UPDATE }
        if (onFail != null) onFail(message) else update { it.copy(note = Note.Failed(op, target, message, field = field)) }
    }

    companion object {
        /** 模型这一层的操作在 [Busy.target]、[Note.Failed.target] 里怎么写：`供应商/模型`（模型名里可以有 `/`，只拿它比对）。 */
        fun modelTarget(provider: String, model: String): String = "$provider/$model"
    }
}

/** 应用这头认出来的失败（不是核心回的话）。 */
enum class LocalFailure {
    /** 和核心之间断了：核心退出了。 */
    CORE_GONE,

    /** 核心的回答读不懂（形状不对）。 */
    BAD_REPLY,
}
