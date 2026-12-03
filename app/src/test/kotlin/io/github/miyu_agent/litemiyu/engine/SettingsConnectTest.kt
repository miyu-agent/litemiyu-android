package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.NewProvider
import io.github.miyu_agent.litemiyu.acp.Secret
import io.github.miyu_agent.litemiyu.acp.json
import org.junit.Assert.assertEquals
import org.junit.Test

/** 首次引导里测试连接通过以后（B-7）：新核心带测试时用的模型，排在最前面。 */
class SettingsConnectTest {
    @Test
    fun onboardingConnectCarriesTheModelTheCoreTestedWith() = harness { h ->
        run {
            val peer = open()
            engine.settings.add(NewProvider.Custom(baseUrl = "http://127.0.0.1:18961/v1", key = Secret("sk-made-up-placeholder")), connect = true)
            peer.answer(peer.expect("_litemiyu/providers/add"), Walk.record("walk", "providers_add-ok"))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            val test = peer.expect("_litemiyu/providers/test")
            // 新核心：回答里带测试时用的模型。
            peer.result(test.get("id"), json("""{"ok":true,"model":"m2","detail":"连接成功"}"""))
            peer.answer(peer.expect("_litemiyu/providers/list"), Walk.record("walk", "providers_list-three"))
            val n = awaitSettings("connected") { it.note is Note.Connected && it.busy == null }.note as Note.Connected
            assertEquals("m2", n.tested)
            assertEquals(listOf("m2", "m1"), OnboardingPlan.orderModels(n.provider.models, n.tested).map { it.id })
            peer.expectNothing()
        }
    }
}
