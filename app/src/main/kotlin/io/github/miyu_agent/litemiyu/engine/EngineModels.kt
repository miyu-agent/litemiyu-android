package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.RpcException
import io.github.miyu_agent.litemiyu.acp.UnexpectedResponseException
import kotlinx.coroutines.launch

/**
 * 打开换模型的面板时（docs/01「模型的资料从哪来」）：在后台对当前会话用的那一家调一次 `_litemiyu/providers/refresh`，回来以后
 * 重取会话的配置项，面板上的模型列表、名字、思考档位跟着换。失败不提示，面板不因为它转圈。
 *
 * 会话的配置项只在开会话、换模型时交来；核心对「换成现在这个模型」不做事、当场回整份配置项（照新的模型列表排的），所以重取就是
 * 对当前的模型再发一次 session/set_config_option。人在这期间换了模型（[Engine.optionCalls] 不是 0，或者当前的模型变了）就不发，
 * 免得把人刚换的换回去。
 */
fun Engine.refreshModelFacts() {
    scope.launch {
        val current = session.model?.currentValue ?: return@launch
        val provider = providerOf(current) ?: return@launch
        settings.refreshQuietly(listOf(provider)) {
            val c = client ?: return@refreshQuietly
            val id = session.sessionId ?: return@refreshQuietly
            if (optionCalls > 0 || session.model?.currentValue != current) return@refreshQuietly
            optionCalls++
            try {
                val options = c.setConfigOption(id, "model", current)
                if (session.sessionId == id) {
                    session = session.copy(options = options)
                    publish()
                }
            } catch (e: RpcException) {
                log("set_config_option (refresh) failed quietly: ${e.code}")
            } catch (e: java.io.IOException) {
                log("set_config_option (refresh) failed quietly: ${e.javaClass.simpleName}")
            } catch (e: UnexpectedResponseException) {
                log("set_config_option (refresh) failed quietly: ${e.message}")
            } finally {
                optionCalls--
            }
        }
    }
}

/** 模型的引用（`供应商/模型`，模型的编号里还可能有「/」）里的供应商。 */
internal fun providerOf(reference: String): String? = reference.substringBefore('/', "").takeIf { it.isNotEmpty() }
