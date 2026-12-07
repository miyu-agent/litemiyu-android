package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpClient
import io.github.miyu_agent.litemiyu.acp.McpList
import io.github.miyu_agent.litemiyu.acp.PresetList
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.UnexpectedResponseException
import io.github.miyu_agent.litemiyu.acp.mcpServers
import io.github.miyu_agent.litemiyu.acp.presets
import io.github.miyu_agent.litemiyu.acp.setMcp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 进一页（一个面板）时取一次的列表（预设、MCP 服务），同 [SkillsHub] 的写法：取不成的记核心的原话（[Listing.error]）或者应用认出来的失败
 * （[Listing.failure]），页面上写一条、给「重试」。线程同 [Engine]：状态只在 [scope] 上改。
 */
data class Listing<T>(
    /** 取到的；还没取到是 null。 */
    val list: T? = null,
    /** 取不成、改不成时核心的原话。 */
    val error: String? = null,
    val failure: LocalFailure? = null,
    /** 正在改的那一项的名字。 */
    val busy: String? = null,
    val loading: Boolean = false,
)

/** [Listing] 的取、改：[fetch] 是取列表的请求。 */
open class ListHub<T> internal constructor(
    protected val scope: CoroutineScope,
    protected val client: () -> AcpClient?,
    private val fetch: suspend (AcpClient) -> T,
) {
    protected val _state = MutableStateFlow(Listing<T>())
    val state: StateFlow<Listing<T>> = _state.asStateFlow()

    /** 取一次：进页时、点了「重试」时、改了以后（照核心再取）。 */
    fun load() {
        scope.launch {
            if (_state.value.loading) return@launch
            val c = client() ?: run {
                _state.value = _state.value.copy(failure = LocalFailure.CORE_GONE)
                return@launch
            }
            _state.value = _state.value.copy(loading = true, error = null, failure = null)
            val got = attempt { fetch(c) }
            _state.value = _state.value.copy(loading = false, list = got ?: _state.value.list)
        }
    }

    protected suspend fun quietly(c: AcpClient): T? = try {
        fetch(c)
    } catch (e: RpcException) {
        null
    } catch (e: java.io.IOException) {
        null
    } catch (e: UnexpectedResponseException) {
        null
    }

    protected suspend fun <R> attempt(body: suspend () -> R): R? = try {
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

/** 预设的列表（`_litemiyu/presets/list`）：设置里「预设」那一页、换预设的面板各取一次。 */
class PresetsHub internal constructor(scope: CoroutineScope, client: () -> AcpClient?) :
    ListHub<PresetList>(scope, client, { it.presets() })

/**
 * 设置里「MCP」那一页（docs/01 第二十七节，docs/02 第三十节）：开关一个发 `mcp/set`、换上核心回的那一项；改不成的（服务已经从配置里删了）写核心的原话，
 * 列表照核心再取一次。改了不用重接会话（全部会话的下一轮生效，同技能）。
 */
class McpHub internal constructor(scope: CoroutineScope, client: () -> AcpClient?) :
    ListHub<McpList>(scope, client, { it.mcpServers() }) {

    fun set(name: String, on: Boolean) {
        scope.launch {
            val c = client() ?: return@launch
            if (_state.value.busy != null) return@launch
            _state.value = _state.value.copy(busy = name, error = null, failure = null)
            val got = attempt { c.setMcp(name, on) }
            val fresh = if (got == null) quietly(c) else null
            val now = _state.value
            val list = now.list
            _state.value = now.copy(
                busy = null,
                list = when {
                    fresh != null -> fresh
                    got != null && list != null -> list.copy(servers = list.servers.map { if (it.name == got.name) got else it })
                    else -> list
                },
            )
        }
    }
}
