package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AcpClient
import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.SkillList
import io.github.miyu_agent.litemiyu.acp.UnexpectedResponseException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 设置里「技能」那一页（docs/01 第二十一节，docs/02 第二十四节）：进页时取一次 `_litemiyu/skills/list`，开关一个发 `skills/set`、
 * 换上核心回的那一项。改了不用重接会话（全部会话的下一轮开始时核心照配置看一次，同终端），所以不碰 [SettingsHub] 的「写过配置」。
 * 线程同 [Engine]：状态只在 [scope] 上改。
 */
class SkillsHub internal constructor(private val scope: CoroutineScope, private val client: () -> AcpClient?) {
    data class State(
        /** 取到的列表；还没取到是 null。 */
        val list: SkillList? = null,
        /** 取不成、改不成时核心的原话。 */
        val error: String? = null,
        /** 应用这头认出来的失败（和核心之间断了、回答的形状不对），界面照它写本地的话。 */
        val failure: LocalFailure? = null,
        /** 正在改的那一个技能的名字。 */
        val busy: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun load() {
        scope.launch {
            val api = client()?.settings ?: return@launch
            val got = attempt { api.skills() } ?: return@launch
            _state.value = _state.value.copy(list = got, error = null, failure = null)
        }
    }

    fun set(name: String, on: Boolean) {
        scope.launch {
            val api = client()?.settings ?: return@launch
            if (_state.value.busy != null) return@launch
            _state.value = _state.value.copy(busy = name, error = null, failure = null)
            val got = attempt { api.setSkill(name, on) }
            val now = _state.value
            val list = now.list
            _state.value = now.copy(
                busy = null,
                list = if (got != null && list != null) list.copy(skills = list.skills.map { if (it.name == got.name) got else it }) else list,
            )
        }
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
