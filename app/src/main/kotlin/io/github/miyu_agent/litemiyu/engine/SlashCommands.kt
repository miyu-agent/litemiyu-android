package io.github.miyu_agent.litemiyu.engine

import io.github.miyu_agent.litemiyu.acp.AvailableCommand
import io.github.miyu_agent.litemiyu.acp.SettingItem

/**
 * 应用自己办的命令（docs/02 第八节第 7 条）：终端里有、核心没经 ACP 报的那几条里，等于手机上已有的一个动作的。不发给核心、
 * 不进时间线、不当成一句话。
 */
enum class AppRun { UNDO, RESTORE, REDO, EDIT, STOP, RENAME, NEW, DELETE, SESSIONS, JUMP, FILES, MODEL, EFFORT, CONFIG, STATUS, COPY, EXPORT, PRESET }

/**
 * 命令列表里的一条：核心报的（[app] 是 null，照旧当一句话交给核心）或者应用自己办的（[app]）。[inputHint] 有的表示名字后面
 * 可以空一格接字（终端清单的 `args`、核心报的 `input`）。
 */
data class MenuCommand(
    val name: String,
    val description: String,
    val inputHint: String?,
    val aliases: List<String> = emptyList(),
    val app: AppRun? = null,
    val takesWords: Boolean = inputHint != null,
)

/** 回车（点发送）时输入框里那一行是什么（终端 `lm2-ui/src/commands.rs` 的 `Line`）。 */
sealed interface SlashLine {
    /** 一条命令，[words] 是名字后面的字（没写的是 null）。 */
    data class Command(val command: MenuCommand, val words: String?) : SlashLine

    /** 像命令、又没有这个命令：说「命令不存在」，字留在框里（终端 `unknown_command`；字留着同 miyu-web 的 `'keep'`）。 */
    data object Unknown : SlashLine

    /** 一句话，照常发。 */
    data object Talk : SlashLine
}

/**
 * 终端的全部命令在手机上各是什么（h96 的盘点；次序照终端清单 `resources/tui/commands.json`，也就是终端命令列表、`/help` 的次序）。
 * [core] 为真的是核心经 ACP 报的那几条：核心报了才列，字用核心给的；[app] 是应用自己办的；两样都不是的（手机上没有意义、要核心加东西
 * 才能办的）不在这张表里，打出来照「命令不存在」。
 */
internal data class CatalogRow(val name: String, val core: Boolean = false, val app: AppRun? = null, val aliases: List<String> = emptyList(), val takesWords: Boolean = false)

object SlashCommands {
    internal val CATALOG = listOf(
        CatalogRow("undo", app = AppRun.UNDO, aliases = listOf("rewind")),
        CatalogRow("restore", app = AppRun.RESTORE),
        CatalogRow("redo", app = AppRun.REDO),
        CatalogRow("edit", app = AppRun.EDIT),
        CatalogRow("stop", app = AppRun.STOP),
        CatalogRow("clear", core = true),
        CatalogRow("compact", core = true),
        CatalogRow("rename", app = AppRun.RENAME, takesWords = true),
        CatalogRow("new", app = AppRun.NEW, takesWords = true),
        CatalogRow("preset", app = AppRun.PRESET, takesWords = true),
        CatalogRow("delete", app = AppRun.DELETE),
        CatalogRow("sessions", app = AppRun.SESSIONS, aliases = listOf("resume")),
        CatalogRow("jump", app = AppRun.JUMP),
        CatalogRow("files", app = AppRun.FILES),
        CatalogRow("model", app = AppRun.MODEL, takesWords = true),
        CatalogRow("effort", app = AppRun.EFFORT, takesWords = true),
        CatalogRow("config", app = AppRun.CONFIG, aliases = listOf("settings")),
        CatalogRow("status", app = AppRun.STATUS),
        CatalogRow("copy", app = AppRun.COPY),
        CatalogRow("export", app = AppRun.EXPORT),
        CatalogRow("loop", core = true),
    )

    /**
     * 列表里的全部（照 miyu-web `model/commands.js` 的 `mergeSpecs`，改成核心为准）：照 [CATALOG] 的次序；核心报的那几条核心报了才列；
     * 应用自己办的，核心哪天也报了同名的一条，就照核心的（交给核心办、用核心的字），不出两条一样的；核心另报的、表里没有的接在最后，
     * 照核心给的次序。[texts] 是应用自己办的那几条的说明和参数的提示（界面的资源，照终端的原文）。[has] 是这个核心办不办得了这一条
     * （撤回、重做、编辑要核心能撤回，恢复要核心能恢复：[available]）；办不了的不列，打出来同没有这条命令。
     */
    fun merge(core: List<AvailableCommand>, has: (AppRun) -> Boolean = { true }, texts: (AppRun) -> Pair<String, String?>): List<MenuCommand> {
        val byName = core.associateBy { it.name }
        val listed = CATALOG.mapNotNull { row ->
            val c = byName[row.name]
            when {
                c != null -> c.toMenu()
                row.app != null && has(row.app) -> texts(row.app).let { (summary, hint) ->
                    MenuCommand(row.name, summary, hint, row.aliases, row.app, takesWords = row.takesWords)
                }
                else -> null
            }
        }
        val known = CATALOG.map { it.name }.toSet()
        return listed + core.filter { it.name !in known }.map { it.toMenu() }
    }

    private fun AvailableCommand.toMenu() = MenuCommand(name, description, inputHint)

    /**
     * 核心带的能力够不够办 [run]（同界面上对应的那个按钮看的能力：重做、编辑、撤回上一句看 `undo`，「恢复」看 `restore`，
     * 「重命名」看 `rename`，`/preset` 要核心能在会话里换预设：[presets] 是握手的 `presets` 能力号，2 起）。
     */
    fun available(run: AppRun, undo: Boolean, restore: Boolean, rename: Boolean, presets: Int = 0): Boolean = when (run) {
        AppRun.UNDO, AppRun.REDO, AppRun.EDIT -> undo
        AppRun.RESTORE -> undo && restore
        AppRun.RENAME -> rename
        AppRun.PRESET -> presets >= io.github.miyu_agent.litemiyu.acp.PresetsApi.SWITCH_VERSION
        else -> true
    }

    /**
     * `/preset 名字`（终端 `app/named.rs`）：照名字比，自带的两个也照给人看的名字比，比法同 [OptionPick.norm]（不分大小写，标点、空白、表情不算）。
     * 只对上一个的交回它（照终端的回车办：切换并设为默认）；对上多个、都对不上的交回 null（开列表）。
     */
    fun presetNamed(words: String, list: io.github.miyu_agent.litemiyu.acp.PresetList): io.github.miyu_agent.litemiyu.acp.Preset? {
        val w = OptionPick.norm(words)
        if (w.isEmpty()) return null
        return list.presets.filter { OptionPick.norm(it.id) == w || OptionPick.norm(it.name) == w }.singleOrNull()
    }

    /**
     * 核心报的命令（经 `session/prompt` 交给核心的）这一刻怎么交（docs/02 第八节第 7 条第 3 小条）。不在跑的照常交（排着的话停着时不跟着发，
     * [Engine.send]）。一轮在跑（含应用这头在撤回、重起核心）时照终端（`core/engine.rs`）：`/compact`、`/clear` 拒（`turn_running`，
     * 不排队，字留在框里）；`/loop off`（`stop`、`clear`）当场停掉循环（终端在引擎线程上当场办；核心能当场停的走
     * `_litemiyu/session/loop/stop`，[loopStopsNow]），这一轮照跑；`/loop` 开循环的排着，这一轮完了交（终端当场开、头一次落进这一轮，
     * ACP 上一轮在跑时 `session/prompt` 回「还在忙」，做不到：交核心的清单）。别的（核心以后报的）照排着的话排着。
     */
    fun coreLine(text: String, commands: List<AvailableCommand>, running: Boolean, loopStopsNow: Boolean, loopStartsNow: Boolean = false): CoreLine {
        if (!running || !SlashNotice.isCommand(text, commands)) return CoreLine.SEND
        val name = typed(text.trim())
        return when {
            name == "compact" || name == "clear" -> CoreLine.REFUSE
            LoopWords.isOff(text) && loopStopsNow -> CoreLine.STOP_LOOP
            LoopWords.isLoop(text) && !LoopWords.isOff(text) && loopStartsNow -> CoreLine.START_LOOP
            else -> CoreLine.SEND
        }
    }

    /**
     * 输入框里的字要不要当命令、名字是什么（终端 `commands.rs` 的 `typed`）：「/」开头，名字紧挨着它，英文字母打头，只有英文字母、数字、
     * `-`、`_`，中间最多一个 `:`；刚打一个「/」也算。`/你吃了吗`、路径（`/home/me/a.txt`）不算。
     */
    fun typed(text: String): String? {
        if (!text.startsWith("/")) return null
        val name = text.substring(1).takeWhile { !it.isWhitespace() }
        val starts = name.isEmpty() || name[0].isAsciiLetter()
        val rest = name.all { it.isAsciiLetter() || it in '0'..'9' || it == '-' || it == '_' || it == ':' }
        return name.takeIf { starts && rest && name.count { it == ':' } <= 1 }
    }

    private fun Char.isAsciiLetter() = this in 'a'..'z' || this in 'A'..'Z'

    /**
     * 回车时这一行是什么（终端 `commands.rs` 的 `read`）：`/名字` 是命令；能带字的命令后面空一格接着的字是它的字；对不上任何一条、
     * 后面也没跟字的是 [SlashLine.Unknown]；别的（不带字的命令后面跟了字、像路径、没有这条命令又跟了字）是一句话。
     */
    fun read(text: String, commands: List<MenuCommand>): SlashLine {
        val t = text.trim()
        val name = typed(t) ?: return SlashLine.Talk
        val words = t.substring(1 + name.length).trim().ifEmpty { null }
        val hit = find(name, commands)
        return when {
            hit != null && words == null -> SlashLine.Command(hit, null)
            hit != null && hit.takesWords -> SlashLine.Command(hit, words)
            hit == null && words == null -> SlashLine.Unknown
            else -> SlashLine.Talk
        }
    }

    /** 名字或者别名正好是 [name] 的那一条。 */
    fun find(name: String, commands: List<MenuCommand>): MenuCommand? =
        commands.firstOrNull { it.name == name || name in it.aliases }

    /**
     * `/stop` 这时有没有可停的：一轮在跑（含在撤回）、开着循环或者挂着定时触发、有在跑的后台命令或者子代理的有；都没有、会话也还没说过话的
     * 照终端说「没有运行中的任务」（终端 `app/session.rs` 的 `nothing_yet`：还没开的会话）。说过话、闲着的照终端什么都不说，照样交核心。
     */
    fun nothingToStop(running: Boolean, looping: Boolean, jobsRunning: Int, untouched: Boolean): Boolean =
        !running && !looping && jobsRunning == 0 && untouched

    /**
     * `/new` 后面写的预设名（终端 `app/presets.rs` 的 `new_session_with`）。[preset] 是核心给的设置项 `sessions.default`（选项是全部预设，
     * 值是默认预设）；没取到的是 null。
     */
    fun newWith(words: String?, preset: SettingItem?): NewWith {
        if (words == null) return NewWith.Open
        val hit = preset?.choices?.firstOrNull { it.value == words || it.label == words }
            ?: return if (preset == null) NewWith.OnlyDefault else NewWith.Unknown(words)
        return if (hit.value == preset.value) NewWith.Open else NewWith.OnlyDefault
    }
}

/** 核心报的命令这一刻怎么交（[SlashCommands.coreLine]）。 */
enum class CoreLine {
    /** 照常交给核心（在跑时照排着的话排着）。 */
    SEND,

    /** 说「回答进行中：请先中断，或者等待回答完成」，字留在框里。 */
    REFUSE,

    /** 当场停掉循环（[Engine.stopLoop]），这一轮照跑。 */
    STOP_LOOP,

    /**
     * 当场开循环（[Engine.startLoopNow]，核心 `loop` ≥ 3；终端在跑时敲 `/loop` 当场开），这一轮照跑；旧的核心没有这一样，照排着的话排着
     * 等这一轮完了交（[SEND]）。
     */
    START_LOOP,
}

/** `/new` 怎么办。 */
sealed interface NewWith {
    /** 开新会话（没写预设名，或者写的就是默认预设）。 */
    data object Open : NewWith

    /** 没有这个预设：照终端说「没有预设「…」」，不开。 */
    data class Unknown(val name: String) : NewWith

    /**
     * 写了别的预设：ACP 的 session/new 指定不了预设（docs/01 第十四节；要核心加），不开，说一句新会话用的是
     * 默认预设、在哪里改。
     */
    data object OnlyDefault : NewWith
}

/** `/model <名字>`、`/effort <档位>` 后面写的字对上了哪一项（终端 `app/models.rs`、`app/effort.rs` 的直接换）。 */
object OptionPick {
    /** 比较时只看字母、数字（不分大小写，标点、空格、表情不算；终端「比较的方法和列表里的搜索一样」）。 */
    fun norm(s: String): String = s.lowercase().filter { it.isLetterOrDigit() }

    /**
     * 模型：写全名（`供应商/模型`，就是选项的值）或者只写模型名（值里第一个 `/` 后面的、或者选项的名字）。正好对上一个的交回它的值；
     * 几个都对得上、一个都对不上的交回 null（终端这时开列表）。
     */
    fun model(words: String, options: List<io.github.miyu_agent.litemiyu.acp.SelectOption>): String? {
        val w = norm(words)
        if (w.isEmpty()) return null
        options.firstOrNull { norm(it.value) == w }?.let { return it.value }
        val hits = options.filter { norm(it.value.substringAfter('/')) == w || norm(it.name) == w }.map { it.value }.distinct()
        return hits.singleOrNull()
    }

    /** 思考程度：档位的值或者名字（不分大小写）；对不上的交回 null（终端这时开列表）。 */
    fun effort(words: String, options: List<io.github.miyu_agent.litemiyu.acp.SelectOption>): String? {
        val w = norm(words)
        if (w.isEmpty()) return null
        return options.filter { norm(it.value) == w || norm(it.name) == w }.map { it.value }.distinct().singleOrNull()
    }

    /**
     * `/rename` 后面的字（终端 `app/rename.rs`）：`-` 去掉标题，别的改成它；不写的交回 null，调的一方照终端说一句用法
     * （主线 MV-3 起不再让 AI 起标题）。
     */
    fun retitle(words: String?): Retitle? = when (words) {
        null -> null
        "-" -> Retitle.Clear
        else -> Retitle.To(words)
    }

    /** `/copy` 复制的：最近一轮有回答的那一段（同收尾行上的「复制」）；没有的是 null。 */
    fun lastAnswer(items: List<ChatItem>): String? =
        items.asReversed().firstNotNullOfOrNull { (it as? ChatItem.Footer)?.answer?.takeIf(String::isNotEmpty) }
}
