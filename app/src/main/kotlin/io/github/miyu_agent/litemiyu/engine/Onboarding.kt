package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.ProviderModel
import io.github.miyu_agent.litemiyu.acp.SettingChoice
import io.github.miyu_agent.litemiyu.acp.SettingItem
import io.github.miyu_agent.litemiyu.acp.SettingKind

/** 首次引导的一步（docs/02 第七节第 5 条；终端首次引导里手机用不上的语言、操作方式、图标、shell 集成不要）。 */
enum class OnbStep {
    MODEL,

    /** 配色方案：对应设置里的「外观」（引导页照 [OnboardingPlan.steps] 的 theme = true 显示它）。 */
    THEME,
    PROMPT,
    PROFILE,
    PRESET,
    FILES,

    /** 是否安装 Linux 环境（docs/03；这台设备没有能装的发行版时不显示，[OnboardingPlan.steps] 的 linux = false）。 */
    LINUX,
    DONE,
}

/** 首次引导的规矩：有哪几步、进来从哪一步开始、要不要提、选默认模型的列表怎么排。不碰界面，JVM 测试守着。 */
object OnboardingPlan {
    /** 用户身份那三项（核心 `settings/list` 里的键）。 */
    val PROFILE_KEYS = listOf("profile.name", "profile.preferred_reply_language", "profile.about")

    /** 默认预设那一项。 */
    const val PRESET_KEY = "sessions.default"

    /**
     * 引导到了「AI 提示词」那一步、还没有自己的提示词时写上的那一句（2026-12-13 项目主人：提示词生成时默认写上这一句，
     * 人在引导里看得到、能改；SY-2）。和核心 `resources/core/prompt-starter.md` 逐字一样（末尾没有换行）：电脑版在首次引导
     * 开始时由核心写，手机的引导由应用经 `prompt/set` 写。
     */
    const val STARTER_PROMPT = "You are a helpful software engineer."

    /** 要不要写上 [STARTER_PROMPT]：读到了提示词、它还跟着内置的（没有自己的 `prompt.md`）、这一趟引导还没写过。 */
    fun shouldSeedPrompt(prompt: io.github.miyu_agent.litemiyu.acp.PromptText?, seeded: Boolean): Boolean =
        prompt != null && prompt.builtin && !seeded

    /** 内置的两个预设（全部功能、最精简）；引导里只在这两个之间选，自定义的预设第一版不做。 */
    val BUILTIN_PRESETS = listOf("full", "bare")

    /** 显示的步骤。[theme] 为假时不显示配色方案一步（引导页传真；外观那一页做出来以前是假）。 */
    fun steps(theme: Boolean = false, linux: Boolean = false): List<OnbStep> =
        OnbStep.entries.filter { (theme || it != OnbStep.THEME) && (linux || it != OnbStep.LINUX) }

    /**
     * 已经做过的步骤：人走过的（点了下一步或者跳过，[seen]），加上模型已经接好的（[modelReady]：有能用的供应商、也设了默认对话模型）、
     * 文件权限已经给了的、Linux 环境已经装了或者正在装的（[linuxReady]）。模型没接好时「模型」一步不算做过（哪怕以前跳过）：引导就是因为没有模型才又提的。
     */
    fun done(seen: Set<OnbStep>, modelReady: Boolean, filesGranted: Boolean, linuxReady: Boolean = false): Set<OnbStep> {
        val out = seen.filterTo(HashSet()) { it != OnbStep.MODEL && it != OnbStep.DONE }
        if (modelReady) out += OnbStep.MODEL
        if (filesGranted) out += OnbStep.FILES
        // 已经装了（或者正在装）Linux 环境的：这一步算做过
        if (linuxReady) out += OnbStep.LINUX
        return out
    }

    /** 进来时从第几步开始：第一个没做过的；都做过了就是「完成」。 */
    fun start(steps: List<OnbStep>, done: Set<OnbStep>): Int =
        steps.indexOfFirst { it !in done }.let { if (it < 0) steps.lastIndex else it }

    /** 这一趟引导显示哪几步、从第几步（[shown] 里的下标）开始。页头的「第几步，共几步」照 [shown] 数，编号连续。 */
    data class Plan(val shown: List<OnbStep>, val start: Int)

    /**
     * 进来的那一刻定下这一趟走哪几步（之后不再变，编号不跳）：开始的那一步以前的照旧列着（上次走过的，能按返回回去看，页头打勾）；
     * 开始以后已经做过的（文件权限早就给了、上次走过的几步）跳过、不算进总数；「完成」总在。往后一步一步走，不再跳。
     * 例：文件权限已经给了 → 五步，最后是「第 5 步，共 5 步」；以前走完过、只是没有模型 → 模型、完成两步。
     */
    fun plan(steps: List<OnbStep>, done: Set<OnbStep>): Plan {
        val from = start(steps, done)
        val shown = steps.filterIndexed { k, s -> k <= from || s !in done || s == OnbStep.DONE }
        return Plan(shown, shown.indexOf(steps[from]))
    }

    /** 页头的编号：第几步（从 1 数）、共几步。 */
    fun label(plan: List<*>, at: Int): Pair<Int, Int> = at + 1 to plan.size

    /**
     * 要不要提引导：没有能用的模型时提（判断来自核心）；有模型、但上次走到一半没走完（[seen] 不空、没 [finished]）也提，接着走。
     * 有模型、从来没进过引导的（例如升级以前就配好了的人）不提。
     */
    fun shouldOffer(hasUsableModel: Boolean, seen: Set<OnbStep>, finished: Boolean): Boolean =
        !hasUsableModel || (seen.isNotEmpty() && !finished)

    /** 选默认模型的列表：核心测试时用的那个（[tested]，模型编号）排在最前面，别的照核心给的次序；只列能选的。 */
    fun orderModels(models: List<ProviderModel>, tested: String?): List<ProviderModel> {
        val pick = models.filter { it.selectable }
        val first = pick.firstOrNull { it.id == tested } ?: return pick
        return listOf(first) + (pick - first)
    }

    /** 预设那一步列哪几个：核心给的选项里内置的两个；核心没给这两个（改了名字）时照核心给的全列。 */
    fun presetChoices(item: SettingItem): List<SettingChoice> =
        item.choices.filter { it.value in BUILTIN_PRESETS }.ifEmpty { item.choices }

    /**
     * 用户身份一步要交给核心的改动：[typed] 是框里的字（键 → 字），和核心现在的值不一样的才交；清空的交 null（恢复默认，同设置页）。
     */
    fun profileChanges(items: List<SettingItem>, typed: Map<String, String>): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        for (item in items) {
            val t = typed[item.key] ?: continue
            val now = item.value?.toString().orEmpty()
            val v = if (item.kind == SettingKind.MULTILINE) t.trimEnd() else t.trim()
            if (v == now) continue
            out[item.key] = v.ifEmpty { null }
        }
        return out
    }
}
