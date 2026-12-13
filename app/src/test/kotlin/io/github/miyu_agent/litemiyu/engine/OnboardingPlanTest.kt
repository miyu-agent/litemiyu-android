package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.PromptText
import io.github.miyu_agent.litemiyu.acp.ProviderModel
import io.github.miyu_agent.litemiyu.acp.SettingItem
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首次引导的规矩（docs/02 第七节第 5 条）：有哪几步、从哪一步开始、跳过做过的（编号连续）、要不要提、模型怎么排、预设和用户身份。 */
class OnboardingPlanTest {
    /** 引导到提示词那一步写上那一句（SY-2）：只在跟着内置的、这一趟还没写过时写；自己写过的（连空的）不动。 */
    @Test
    fun thePromptStepSeedsTheStarterOnlyOverTheBuiltinOne() {
        assertEquals("You are a helpful software engineer.", OnboardingPlan.STARTER_PROMPT)
        assertTrue(OnboardingPlan.shouldSeedPrompt(PromptText("", builtin = true), seeded = false))
        assertFalse("这一趟写过了", OnboardingPlan.shouldSeedPrompt(PromptText("", builtin = true), seeded = true))
        assertFalse("还没读到", OnboardingPlan.shouldSeedPrompt(null, seeded = false))
        assertFalse("自己写过的", OnboardingPlan.shouldSeedPrompt(PromptText("我自己写的😀", builtin = false), seeded = false))
        assertFalse("自己清空的", OnboardingPlan.shouldSeedPrompt(PromptText("", builtin = false), seeded = false))
    }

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

    private fun plan(seen: Set<OnbStep>, modelReady: Boolean, filesGranted: Boolean) =
        OnboardingPlan.plan(steps, OnboardingPlan.done(seen, modelReady, filesGranted))

    /** 一趟里每一步的页头：「第几步，共几步」。 */
    private fun labels(p: OnboardingPlan.Plan) = p.shown.indices.map { OnboardingPlan.label(p.shown, it) }

    @Test
    fun aFreshStartBeginsAtTheModel() {
        val p = plan(emptySet(), modelReady = false, filesGranted = false)
        assertEquals(steps, p.shown)
        assertEquals(0, p.start)
        assertEquals(listOf(1 to 6, 2 to 6, 3 to 6, 4 to 6, 5 to 6, 6 to 6), labels(p))
    }

    @Test
    fun filesAlreadyGrantedIsLeftOutAndTheNumbersStayContinuous() {
        // 真机上看到的：「所有文件访问」已经允许，原来第 4 步之后直接到「第 6 步，共 6 步」
        val p = plan(emptySet(), modelReady = false, filesGranted = true)
        assertEquals(listOf(OnbStep.MODEL, OnbStep.PROMPT, OnbStep.PROFILE, OnbStep.PRESET, OnbStep.DONE), p.shown)
        assertEquals(listOf(1 to 5, 2 to 5, 3 to 5, 4 to 5, 5 to 5), labels(p))
    }

    @Test
    fun walkedBeforeButNoModelIsOnlyTheModelAndDone() {
        // 以前走完过引导，只是没配供应商：原来从第 1 步直接跳到第 6 步
        val walked = setOf(OnbStep.MODEL, OnbStep.PROMPT, OnbStep.PROFILE, OnbStep.PRESET, OnbStep.FILES)
        val p = plan(walked, modelReady = false, filesGranted = false)
        assertEquals(listOf(OnbStep.MODEL, OnbStep.DONE), p.shown)
        assertEquals(0, p.start)
        assertEquals(listOf(1 to 2, 2 to 2), labels(p))
        // 模型以前跳过、几步走过一部分：没走过的照旧在
        val some = plan(setOf(OnbStep.MODEL, OnbStep.PROMPT, OnbStep.PROFILE), modelReady = false, filesGranted = false)
        assertEquals(listOf(OnbStep.MODEL, OnbStep.PRESET, OnbStep.FILES, OnbStep.DONE), some.shown)
    }

    @Test
    fun comingBackHalfwayResumesAtTheFirstStepNotDone() {
        // 上次接好了模型、走过提示词就退出了：从用户身份开始，前面两步照旧列着（打勾，能按返回回去），编号接着数
        val p = plan(setOf(OnbStep.MODEL, OnbStep.PROMPT), modelReady = true, filesGranted = false)
        assertEquals(steps, p.shown)
        assertEquals(steps.indexOf(OnbStep.PROFILE), p.start)
        assertEquals(3 to 6, OnboardingPlan.label(p.shown, p.start))
        // 文件权限早就给了：开始以后的「文件」不显示，预设之后就是完成
        val granted = plan(setOf(OnbStep.PROMPT, OnbStep.PROFILE), modelReady = true, filesGranted = true)
        assertEquals(listOf(OnbStep.MODEL, OnbStep.PROMPT, OnbStep.PROFILE, OnbStep.PRESET, OnbStep.DONE), granted.shown)
        assertEquals(OnbStep.PRESET, granted.shown[granted.start])
        assertEquals(listOf(4 to 5, 5 to 5), labels(granted).drop(3))
        // 都做过了：只剩「完成」前面的照旧列着，从「完成」开始
        val all = plan(OnbStep.entries.toSet(), modelReady = true, filesGranted = true)
        assertEquals(OnbStep.DONE, all.shown[all.start])
        assertEquals(steps.lastIndex, OnboardingPlan.start(steps, OnboardingPlan.done(OnbStep.entries.toSet(), true, true)))
    }

    @Test
    fun eachStepOnItsOwn() {
        // 每一步各自在不在：只有那一步做过（在开始以后）的时候不显示；模型没接好时「模型」总在（哪怕以前跳过）
        for (s in listOf(OnbStep.PROMPT, OnbStep.PROFILE, OnbStep.PRESET)) {
            val p = plan(setOf(s), modelReady = false, filesGranted = false)
            assertEquals(steps - s, p.shown)
            assertEquals(5, p.shown.size)
        }
        assertEquals(steps - OnbStep.FILES, plan(emptySet(), false, filesGranted = true).shown)
        assertEquals(steps, plan(setOf(OnbStep.MODEL), modelReady = false, filesGranted = false).shown)
        // 模型接好了、别的都没做：从提示词开始，模型那一步在前面（打勾）
        val ready = plan(emptySet(), modelReady = true, filesGranted = false)
        assertEquals(steps, ready.shown)
        assertEquals(1, ready.start)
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

    @Test
    fun theLinuxStepComesBeforeDoneAndCountsAsDoneOnceInstalled() {
        val withLinux = OnboardingPlan.steps(linux = true)
        assertEquals(
            listOf(OnbStep.MODEL, OnbStep.PROMPT, OnbStep.PROFILE, OnbStep.PRESET, OnbStep.FILES, OnbStep.LINUX, OnbStep.DONE),
            withLinux,
        )
        // 这台设备没有能装的发行版：没有这一步
        assertFalse(OnbStep.LINUX in OnboardingPlan.steps(linux = false))
        // 文件已经允许、Linux 环境已经装了：两步都跳过，不算进总数
        val p = OnboardingPlan.plan(withLinux, OnboardingPlan.done(emptySet(), modelReady = false, filesGranted = true, linuxReady = true))
        assertEquals(listOf(OnbStep.MODEL, OnbStep.PROMPT, OnbStep.PROFILE, OnbStep.PRESET, OnbStep.DONE), p.shown)
        // 上次走到 Linux 那一步、跳过了，这次只差模型：模型、完成两步
        val back = OnboardingPlan.plan(
            withLinux,
            OnboardingPlan.done(setOf(OnbStep.PROMPT, OnbStep.PROFILE, OnbStep.PRESET, OnbStep.FILES, OnbStep.LINUX), modelReady = false, filesGranted = false),
        )
        assertEquals(listOf(OnbStep.MODEL, OnbStep.DONE), back.shown)
        // 还没装：在文件后面、完成前面，第 6 步，共 7 步
        val fresh = OnboardingPlan.plan(withLinux, OnboardingPlan.done(setOf(OnbStep.PROMPT, OnbStep.PROFILE, OnbStep.PRESET, OnbStep.FILES), true, false))
        assertEquals(OnbStep.LINUX, fresh.shown[fresh.start])
        assertEquals(6 to 7, OnboardingPlan.label(fresh.shown, fresh.start))
    }
}
