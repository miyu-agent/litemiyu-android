package io.github.miyu_agent.litemiyu.linux

/** 装的卡片上能点的几样（[TaskActions.of] 定给哪几样）。 */
enum class TaskAction {
    /** 回到清单换一个发行版（引导里，发行版没装成时）。 */
    OTHER,

    /** 关掉这张卡片（设置里，结束了的）。 */
    DISMISS,

    /** 取消在做的（下了的留着）。 */
    CANCEL,

    /** 引导里：这次先不装，进下一步（在做的先取消，下了的留着）。 */
    SKIP,

    /** 重来：卡住的断开重来、没成的再装一遍（下了的接着下）。 */
    RETRY,

    /** 取消了的接着装。 */
    RESUME,

    /** 发行版装好了、Python 和 git 没装上：只装它们。 */
    SETUP_TOOLS,
}

/**
 * 一件装的事的卡片上给哪几个按钮（引导那一步、设置页共用；不碰界面，JVM 测试守着）。规矩（项目主人：「下载失败的话要给重试和跳过的按钮」）：
 * - 在做的：[TaskAction.CANCEL]；卡住了（[LinuxTask.stalledFor]）多一个 [TaskAction.RETRY]，引导里「取消」换成 [TaskAction.SKIP]。
 * - 没成的：能重来的都给重来（取消了的是「继续安装」、只差 Python 和 git 的是「装 Python 和 git」）；引导里再给「跳过」和「换一个发行版」，
 *   设置里给「关闭」。重来不了的（没有这台手机的包、解不开这种包、这个发行版的 Python 要自己装）只给后面那几样。
 * - 装好了的：引导里不给（页底是「下一步」），设置里给「关闭」。
 * 从左到右照列表的先后排，最主要的（重来）在最右边。
 */
object TaskActions {
    fun of(task: LinuxTask, onboarding: Boolean, stalled: Boolean): List<TaskAction> {
        if (task.active) {
            val stop = if (onboarding && stalled) TaskAction.SKIP else TaskAction.CANCEL
            return if (stalled) listOf(stop, TaskAction.RETRY) else listOf(TaskAction.CANCEL)
        }
        val again = again(task)
        val failed = task.failure != null && task.failure.tools != ToolsFailure.UNSUPPORTED
        return buildList {
            if (onboarding) {
                if (!failed) return@buildList
                if (task.phase == TaskPhase.FAILED) add(TaskAction.OTHER)
                add(TaskAction.SKIP)
            } else {
                add(TaskAction.DISMISS)
            }
            if (again != null) add(again)
        }
    }

    /** 没成的那件重来是哪一种；重来不了、不用重来的是 null。 */
    fun again(task: LinuxTask): TaskAction? {
        val f = task.failure ?: return null
        if (f.tools == ToolsFailure.UNSUPPORTED) return null
        if (f.tools != null) return TaskAction.SETUP_TOOLS
        return when (f.install) {
            FailureKind.UNAVAILABLE, FailureKind.UNSUPPORTED_FORMAT -> null
            FailureKind.CANCELLED -> TaskAction.RESUME
            else -> TaskAction.RETRY
        }
    }

    /**
     * 没成的时候下了多少留着（`.part` 留着，下次接着下）：在下载那一段停下的、下了一些的，交回（已下、一共）；校验不对的已经删了，
     * 别的段停下的不说（包已经下全了，重试不再下）。
     */
    fun kept(task: LinuxTask): Pair<Long, Long>? {
        val f = task.failure ?: return null
        if (f.stage != TaskPhase.DOWNLOAD || f.install == FailureKind.CHECKSUM || f.install == null) return null
        return if (task.done > 0 && task.total > 0) task.done to task.total else null
    }
}
