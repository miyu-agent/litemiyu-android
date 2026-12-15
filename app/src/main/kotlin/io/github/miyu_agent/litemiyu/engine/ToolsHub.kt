package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpClient
import io.github.miyu_agent.litemiyu.acp.BundledTool
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.UnexpectedResponseException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 设置里「工具」那一页（随应用带的工具的开关，核心 AD-107）：进页时取一次 `_litemiyu/tools/list`，开关一件发 `tools/set`、换上核心回的那一件。
 * 同 [SkillsHub]：改了不用重接会话（全部会话的下一轮开始时核心照配置看一次），所以不碰 [SettingsHub] 的「写过配置」。设置首页也用它看
 * 有没有工具（空表的不列这一页）。线程同 [Engine]：状态只在 [scope] 上改。
 */
class ToolsHub internal constructor(private val scope: CoroutineScope, private val client: () -> AcpClient?) {
    data class State(
        /** 取到的列表；还没取到是 null。 */
        val list: List<BundledTool>? = null,
        /** 取不成、改不成时核心的原话。 */
        val error: String? = null,
        /** 应用这头认出来的失败（和核心之间断了、回答的形状不对），界面照它写本地的话。 */
        val failure: LocalFailure? = null,
        /** 正在改的那一件的名字。 */
        val busy: String? = null,
        /** 正在取列表。 */
        val loading: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** 取一次列表：进页时、取不成以后点「重试」时。 */
    fun load() {
        scope.launch {
            if (_state.value.loading) return@launch
            val api = client()?.settings ?: run {
                _state.value = _state.value.copy(failure = LocalFailure.CORE_GONE)
                return@launch
            }
            _state.value = _state.value.copy(loading = true, error = null, failure = null)
            val got = attempt { api.tools() }
            _state.value = _state.value.copy(loading = false, list = got ?: _state.value.list)
        }
    }

    fun set(name: String, on: Boolean) {
        scope.launch {
            val api = client()?.settings ?: return@launch
            if (_state.value.busy != null) return@launch
            _state.value = _state.value.copy(busy = name, error = null, failure = null)
            val got = attempt { api.setTool(name, on) }
            // 改不成（没有这件了、配置读不懂）：照核心再取一次列表（取不成留着原来的），核心的原话照旧写在上面
            val fresh = if (got == null) quietly { api.tools() } else null
            val now = _state.value
            val list = now.list
            _state.value = now.copy(
                busy = null,
                list = when {
                    fresh != null -> fresh
                    got != null && list != null -> list.map { if (it.name == got.name) got else it }
                    else -> list
                },
            )
        }
    }

    private suspend fun <T> quietly(body: suspend () -> T): T? = try {
        body()
    } catch (e: RpcException) {
        null
    } catch (e: java.io.IOException) {
        null
    } catch (e: UnexpectedResponseException) {
        null
    }

    private suspend fun <T> attempt(body: suspend () -> T): T? = try {
        body()
    } catch (e: RpcException) {
        _state.value = _state.value.copy(error = e.message.orEmpty())
        null
    } catch (e: java.io.IOException) {
        _state.value = _state.value.copy(failure = LocalFailure.CORE_GONE)
        null
    } catch (e: UnexpectedResponseException) {
        _state.value = _state.value.copy(failure = LocalFailure.BAD_REPLY)
        null
    }
}
