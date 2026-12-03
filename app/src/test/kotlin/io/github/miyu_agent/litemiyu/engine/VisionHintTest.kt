package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.KeyState
import io.github.miyu_agent.litemiyu.acp.Provider
import io.github.miyu_agent.litemiyu.acp.ProviderList
import io.github.miyu_agent.litemiyu.acp.ProviderModel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** 当前模型看不看得了图：照 providers/list 的 images 和 vision（核心给的）。 */
class VisionHintTest {
    private fun model(id: String, images: Boolean) = ProviderModel(id, id, true, images, emptyList(), false)

    private fun list(vision: String?) = ProviderList(
        listOf(
            Provider("magpie", "magpie", null, "openai-chat", "https://x", KeyState.SECRET, true, null,
                listOf(model("opencode-go/deepseek-v4.1-flash", false), model("opencode-go/看图🙂", true)), null, null, JSONObject()),
        ),
        chat = "magpie/opencode-go/deepseek-v4.1-flash",
        vision = vision,
        broken = null,
    )

    @Test
    fun modelsThatSeeImagesNeedNoHint() {
        assertEquals(VisionHint.None, VisionHint.of("magpie/opencode-go/看图🙂", list(null)))
    }

    @Test
    fun blindModelsSayWhatTheCoreWillDo() {
        assertEquals(VisionHint.NamesOnly, VisionHint.of("magpie/opencode-go/deepseek-v4.1-flash", list(null)))
        assertEquals(
            VisionHint.Described("magpie/opencode-go/看图🙂"),
            VisionHint.of("magpie/opencode-go/deepseek-v4.1-flash", list("magpie/opencode-go/看图🙂")),
        )
    }

    @Test
    fun unknownModelsOrNoListSayNothing() {
        assertEquals(VisionHint.None, VisionHint.of(null, list(null)))
        assertEquals(VisionHint.None, VisionHint.of("magpie/opencode-go/deepseek-v4.1-flash", null))
        assertEquals(VisionHint.None, VisionHint.of("other/m1", list(null)))
        assertEquals(VisionHint.None, VisionHint.of("magpie/nope", list(null)))
        assertEquals(VisionHint.None, VisionHint.of("noslash", list(null)))
    }

    @Test
    fun theHintFollowsTheModelThisSessionUsesNow() {
        val l = list("magpie/opencode-go/看图🙂")
        // 同一份资料：会话中途换了模型，提示跟着变
        assertEquals(VisionHint.None, VisionHint.of("magpie/opencode-go/看图🙂", l))
        assertEquals(VisionHint.Described("magpie/opencode-go/看图🙂"), VisionHint.of("magpie/opencode-go/deepseek-v4.1-flash", l))
    }
}
