package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ProviderModel
import io.github.miyu_agent.litemiyu.acp.SettingItem
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首次引导的规矩（docs/02 第七节第 5 条）：有哪几步、从哪一步开始、往后跳过做过的、要不要提、模型怎么排、预设和用户身份。 */
class OnboardingPlanTest {
    private val steps = OnboardingPlan.steps()

    @Test
    fun noLanguageStepAndTheColorStepWaitsForTheAppearancePage() {
        assertEquals(
            listOf(OnbStep.MODEL, OnbStep.PROMPT, OnbStep.PROFILE, OnbStep.PRESET, OnbStep.FILES, OnbStep.DONE),
            steps,
        )
        // 外观那一页做好以后配色方案排在模型后面。
        assertEquals(OnbStep.THEME, OnboardingPlan.steps(theme = true)[1])
    }

    @Test
    fun aFreshStartBeginsAtTheModel() {
        val done = OnboardingPlan.done(emptySet(), modelReady = false, filesGranted = false)
        assertEquals(0, OnboardingPlan.start(steps, done))
        // 一步一步往后走。
        assertEquals(1, OnboardingPlan.next(steps, 0, done))
        assertEquals(steps.lastIndex, OnboardingPlan.next(steps, steps.lastIndex - 1, done))
    }

    @Test
    fun comingBackHalfwayResumesAtTheFirstStepNotDone() {
        // 上次接好了模型、走过提示词就退出了：从用户身份开始。
        val done = OnboardingPlan.done(setOf(OnbStep.MODEL, OnbStep.PROMPT), modelReady = true, filesGranted = false)
        assertEquals(steps.indexOf(OnbStep.PROFILE), OnboardingPlan.start(steps, done))
        // 文件权限早就给了：预设之后直接到完成。
        val granted = OnboardingPlan.done(setOf(OnbStep.PROMPT, OnbStep.PROFILE), modelReady = true, filesGranted = true)
        assertEquals(steps.indexOf(OnbStep.DONE), OnboardingPlan.next(steps, steps.indexOf(OnbStep.PRESET), granted))
        // 都做过了：从「完成」开始。
        val all = OnboardingPlan.done(OnbStep.entries.toSet(), modelReady = true, filesGranted = true)
        assertEquals(steps.lastIndex, OnboardingPlan.start(steps, all))
    }

    @Test
    fun theModelStepIsNotDoneWhileThereIsNoModelEvenIfSkippedBefore() {
        val done = OnboardingPlan.done(setOf(OnbStep.MODEL, OnbStep.PROMPT, OnbStep.PROFILE), modelReady = false, filesGranted = false)
        assertEquals(0, OnboardingPlan.start(steps, done))
        // 接好模型以后往后跳过做过的两步。
        assertEquals(steps.indexOf(OnbStep.PRESET), OnboardingPlan.next(steps, 0, done))
    }

    @Test
    fun offeredWithoutAModelOrWhenLeftHalfway() {
        assertTrue(OnboardingPlan.shouldOffer(hasUsableModel = false, seen = emptySet(), finished = false))
        assertTrue("no model again after finishing", OnboardingPlan.shouldOffer(false, setOf(OnbStep.PROMPT), finished = true))
        assertTrue("left halfway", OnboardingPlan.shouldOffer(true, setOf(OnbStep.MODEL), finished = false))
        assertFalse("set up before onboarding existed", OnboardingPlan.shouldOffer(true, emptySet(), finished = false))
        assertFalse(OnboardingPlan.shouldOffer(true, setOf(OnbStep.MODEL, OnbStep.PROMPT), finished = true))
    }

    @Test
    fun theTestedModelComesFirstOnlySelectableOnesAreListed() {
        val models = listOf(model("a"), model("b", selectable = false), model("c"), model("d🙂"))
        assertEquals(listOf("c", "a", "d🙂"), OnboardingPlan.orderModels(models, "c").map { it.id })
        // 核心没说测试时用的哪个（旧核心给 null），或者说的那个不在列表里：照原来的次序。
        assertEquals(listOf("a", "c", "d🙂"), OnboardingPlan.orderModels(models, null).map { it.id })
        assertEquals(listOf("a", "c", "d🙂"), OnboardingPlan.orderModels(models, "b").map { it.id })
    }

    @Test
    fun presetsAreTheTwoBuiltInOnes() {
        val item = choiceItem(listOf("full" to "全部功能", "mine" to "我的预设", "bare" to "无功能"))
        assertEquals(listOf("全部功能", "无功能"), OnboardingPlan.presetChoices(item).map { it.label })
        // 核心改了内置预设的名字：照核心给的全列。
        val renamed = choiceItem(listOf("all" to "全部", "none" to "无"))
        assertEquals(listOf("all", "none"), OnboardingPlan.presetChoices(renamed).map { it.value })
    }

    @Test
    fun onlyChangedProfileFieldsAreSentAndClearedOnesReset() {
        val items = listOf(
            textItem("profile.name", "text", "小林"),
            textItem("profile.preferred_reply_language", "text", null),
            textItem("profile.about", "multiline", "写 Rust 的\n"),
        )
        val changes = OnboardingPlan.profileChanges(
            items,
            mapOf("profile.name" to "  小林 ", "profile.preferred_reply_language" to "中文", "profile.about" to ""),
        )
        assertEquals(mapOf("profile.preferred_reply_language" to "中文", "profile.about" to null), changes)
        assertEquals(emptyMap<String, Any?>(), OnboardingPlan.profileChanges(items, emptyMap()))
    }

    private fun model(id: String, selectable: Boolean = true) = ProviderModel(id, id, selectable, false, emptyList(), false)

    private fun choiceItem(choices: List<Pair<String, String>>): SettingItem = checkNotNull(
        SettingItem.parse(
            JSONObject().put("key", OnboardingPlan.PRESET_KEY).put("kind", "choice").put("label", "默认预设").put("value", "full")
                .put("choices", JSONArray(choices.map { JSONObject().put("value", it.first).put("label", it.second) })),
        ),
    )

    private fun textItem(key: String, kind: String, value: String?): SettingItem = checkNotNull(
        SettingItem.parse(JSONObject().put("key", key).put("kind", kind).put("label", key).put("value", value ?: JSONObject.NULL)),
    )
}
