package io.github.miyu_agent.litemiyu.engine

/**
 * 一个打开过的会话在应用这一头的全部状态（docs/02 第二节）：消息列表、在不在跑、配置项、用量……（[session]），和这一轮要记的几样。
 * Engine 按会话编号存着几份（[Engine.chats]），「正在看的会话」只是指向其中一份（[Engine.view]）。只在 Engine 的那一条线程上改。
 */
internal class Chat(wallClock: () -> Long) {
    /** 会话本身（[OpenSession.items] 在这里不用：交给页面时才照 [transcript] 填）。 */
    var session = OpenSession()
    val transcript = Transcript(wallClock)

    /** 这一轮发出时用的模型（脚注写它）。 */
    var turnModel: String? = null

    /** 列表里显示着的、界面发的图（这一份收掉、删会话时交给 Engine 的 discard 删掉）。 */
    val shownPictures = ArrayList<String>()

    /** 打开以后设置改过（[Engine.reattach]）。 */
    var stale = false

    /**
     * 这一轮有没有过任何输出（回答的字、思考、工具调用）。终端里还没有输出就被打断的一轮会被撤掉、那句话回到输入框
     * （`lm2-ui/src/app/takeback.rs`），以后接核心的撤回时看它。
     */
    var turnOutput = false

    /** 停下这一轮时它还没有任何输出、也没有排着的话：结束以后撤掉它、那句话放回输入框（[Engine.promptFinished]）。 */
    var takeBack = false

    /** 这个会话里开过一轮（[OpenSession.spoke]，记在会话本身上，界面也读得到）。 */
    var spoke: Boolean
        get() = session.spoke
        set(v) {
            if (session.spoke != v) session = session.copy(spoke = v)
        }

    /** 正在跑的是核心自己开的一轮（[ChatItem.Woke] 打头）：它的轮号。 */
    var wokeTurn: Long? = null

    /**
     * 这一份的消息列表不全，要用时得 session/load 重来：核心对一个没在内存里的会话发来了东西（核心自己开的一轮），
     * 或者核心重新起过（新的核心里这个会话还没打开）。
     */
    var reload = false

    /** 一轮在跑时人要改的名：这一轮完了、接着发排着的话以前改（终端「等到空当再改」，[Engine.afterTurn]）。 */
    var pendingRename: Retitle? = null

    /**
     * 这一轮是「全部停下」停的（`/stop`、右侧边栏的「全部停止」，[stopEverything]）：结束以后排着的话留着不发，下次说话时一起发（终端
     * `/stop`：「排在输入框上方的话会留在对话里，不会马上发给 AI，你下次说话时它们一起发出」，[Hold.STOPPED]）。
     */
    var holdAfterStop = false

    /** 这个会话的后台命令和子代理（核心的整份列表，[Engine.jobsArrived]）。 */
    var jobs: io.github.miyu_agent.litemiyu.acp.JobList = io.github.miyu_agent.litemiyu.acp.JobList.EMPTY

    /** 点掉了的核心的提示（key 和字）：这次运行里同一句不再出（[Engine.coreNotice]）。 */
    val dismissedNotices = HashSet<Pair<String, String>>()

    /** 载入不成以后自动再试了几次（[Engine.retryLoad]）。 */
    var loadTries = 0

    /** 最近一次被看、被用的先后（收掉最久没用的那几份）。 */
    var used = 0L

    /** 选了「压缩并切换」、等 `/compact` 那一轮结束再换的预设（EnginePresets.kt）。 */
    var presetPlan: PresetPlan? = null

    /** 最近一次 `/compact`、`/clear` 的结果标记（`notice`）：「压缩并切换」照它看压没压成。 */
    var lastSlash: io.github.miyu_agent.litemiyu.acp.SlashResult? = null

    /** 分段载入（核心带 history 时）：更早的从哪儿取、还有没有、在不在取（EnginePages.kt）；整份载入的是 null。 */
    var paging: Paging? = null

    /** 分段载入的回答到了以后还要补几段（行太少时），补完才算重放完、交给页面（[Engine.afterLoad]）：这时重放完了也先别交。 */
    var holdReplay = false

    /** 离开时放掉过几次手里的行（[Engine.trimAway]）：页面照它换一份新的列表位置（[OpenSession.trims]）。 */
    var trims = 0

    val id: String? get() = session.sessionId
}

/** 一个会话在会话列表上的标记（docs/02 第十节，照 miyu-web 侧边栏）。默认的（都没有）不进 [Engine.activity]。 */
data class SessionActivity(
    /** 有一轮在跑。 */
    val running: Boolean = false,
    /** 在等你回答提问。 */
    val waiting: Boolean = false,
    /** 做完了还没看（不在看的时候结束的）。 */
    val unseen: Unseen? = null,
    /** 标题（「正在工作」的通知上写）。 */
    val title: String? = null,
    /** 在跑的后台命令、子代理一共几个（核心的列表，docs/01 第十一节）。 */
    val jobs: Int = 0,
    /**
     * 开着循环或者挂着定时触发（docs/01 第二十节）：到点自己开一轮、自己花钱，抽屉上标着；前台服务留着（不拿唤醒锁，[busy] 不算它）。
     * [loopNext] 是下一次的时刻（毫秒；AI 还没定的是 null）。
     */
    val looping: Boolean = false,
    val loopNext: Long? = null,
    /** 挂着的是 AI 定的一次定时触发（不是循环）。 */
    val loopOnce: Boolean = false,
) {
    /** 在忙：一轮在跑，或者后台还有在跑的（前台服务、唤醒锁、删会话前的确认看它）。 */
    val busy: Boolean get() = running || jobs > 0

    val quiet: Boolean get() = !busy && !waiting && unseen == null && !looping
}

/** 做完了还没看的那一轮是怎么结束的。 */
enum class Unseen { DONE, FAILED }

/** 不在看的会话有事了（应用里的横幅，点了切过去）：做完、出错、在等你。 */
data class OtherNote(val sessionId: String, val kind: Kind, val title: String?) {
    enum class Kind { DONE, FAILED, WAITING }
}

/** 一轮结束了（不管在不在看；系统通知用）。[outcome] 是怎么结束的。 */
data class TurnEnd(val sessionId: String, val outcome: TurnOutcome, val title: String?)
