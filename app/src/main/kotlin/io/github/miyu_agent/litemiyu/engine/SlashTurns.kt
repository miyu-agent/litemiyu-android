package io.github.miyu_agent.litemiyu.engine

/**
 * `/undo`、`/restore`、`/redo`、`/edit`、`/delete`、`/export` 这一刻怎么办（纯函数，测试用；docs/02 第八节第 7 条第 9 小条）。都照终端
 * `lm2-ui/src/app/keys.rs` 的 `run`：会话还没说过话的先照 `nothing_yet` 当场答（终端没开会话时），再照各自那一段：
 * - `/undo`（`app/undo.rs`）：有排着的先退回最新的那一条（一次一条），没有的才撤回上一轮；一轮在跑时引擎拒 `turn_running`。
 * - `/restore`：没有能恢复的照 `nothing_to_unrevert`；在跑时核心回「还在忙」（手机上这时本来就没有能恢复的：开了一轮就不能恢复了）。
 * - `/redo`、`/edit`（`app/redo.rs` 的 `redoable`）：在跑的 `turn_running`；最后一轮不是你说的话开的、没有能撤的 `not_redoable`。
 * - `/delete`（`app/sessions.rs` 的 `delete_current`）、`/export`：说过话的就办（手机上 `/delete` 先问一句，见 [TurnPlan.AskDelete]）。
 *
 * [running] 含应用这头正在撤回、恢复、重起核心（[OpenSession.reverting]：这时核心那头同样在忙）。
 */
object SlashTurns {
    class Facts(
        val untouched: Boolean,
        val running: Boolean,
        /** 排着的话里最新的那一条（没有的是 null）。 */
        val newestQueued: Long?,
        /** 这一刻有能恢复的撤回（[OpenSession.restorable]）。 */
        val restorable: Boolean,
        /** 重做那一行（[TurnRules.redoFooter]）有没有。 */
        val redoable: Boolean,
        /** 能编辑的最后一句（最后一句你说的话，能撤的才算；[TurnRules.editable]）。 */
        val lastEditable: String?,
    )

    fun plan(run: AppRun, f: Facts): TurnPlan = when (run) {
        AppRun.UNDO -> when {
            f.newestQueued != null -> TurnPlan.Withdraw(f.newestQueued)
            f.untouched -> TurnPlan.Refuse(Refusal.NOTHING_TO_REVERT)
            f.running -> TurnPlan.Refuse(Refusal.TURN_RUNNING)
            else -> TurnPlan.Undo
        }
        AppRun.RESTORE -> when {
            f.untouched || !f.restorable -> TurnPlan.Refuse(Refusal.NOTHING_TO_UNREVERT)
            f.running -> TurnPlan.Refuse(Refusal.TURN_RUNNING)
            else -> TurnPlan.Restore
        }
        AppRun.REDO -> when {
            f.untouched -> TurnPlan.Refuse(Refusal.NOT_REDOABLE)
            f.running -> TurnPlan.Refuse(Refusal.TURN_RUNNING)
            !f.redoable -> TurnPlan.Refuse(Refusal.NOT_REDOABLE)
            else -> TurnPlan.Redo
        }
        AppRun.EDIT -> when {
            f.untouched -> TurnPlan.Refuse(Refusal.NOT_REDOABLE)
            f.running -> TurnPlan.Refuse(Refusal.TURN_RUNNING)
            else -> f.lastEditable?.let { TurnPlan.Edit(it) } ?: TurnPlan.Refuse(Refusal.NOT_REDOABLE)
        }
        AppRun.DELETE -> if (f.untouched) TurnPlan.Refuse(Refusal.NOTHING_TO_DELETE) else TurnPlan.AskDelete
        AppRun.EXPORT -> if (f.untouched) TurnPlan.Refuse(Refusal.NOTHING_TO_EXPORT) else TurnPlan.Export
        else -> error("not a turn command: $run")
    }

    /** 最后一句你说的话能编辑的话是它的 key（终端 `/edit` 编的是最后一轮那一句）；不能的是 null。 */
    fun lastEditable(items: List<ChatItem>): String? {
        val last = items.lastOrNull { it is ChatItem.User } ?: return null
        return last.key.takeIf { it in TurnRules.editable(items) }
    }
}

/** 终端那几句当场答的话（`refusal_hints` 的代号；字在 `strings_commands.xml`）。 */
enum class Refusal { TURN_RUNNING, NOTHING_TO_REVERT, NOTHING_TO_UNREVERT, NOT_REDOABLE, NOTHING_TO_DELETE, NOTHING_TO_EXPORT }

sealed interface TurnPlan {
    data class Refuse(val why: Refusal) : TurnPlan

    /** 退回排着的 [id]（同点排着的那一条的撤回：字放回输入框）。 */
    data class Withdraw(val id: Long) : TurnPlan

    /** 撤回上一轮（同加号菜单「撤回上一句」）。 */
    data object Undo : TurnPlan

    /** 同正文底下「已撤回 · 恢复」。 */
    data object Restore : TurnPlan

    /** 同收尾行的「重做」。 */
    data object Redo : TurnPlan

    /** 同那一句下面的「编辑」（[key] 是那一句）。 */
    data class Edit(val key: String) : TurnPlan

    /**
     * 删掉这个会话：先问一句（手机上删会话都先问；终端 `/delete` 不问，一轮在跑时拒。手机上照抽屉里的删除：在跑的也能删，问的时候写明
     * 会被停下，同一件事一个判断）。
     */
    data object AskDelete : TurnPlan

    /** 开导出的面板（同抽屉里会话的菜单「导出…」）。 */
    data object Export : TurnPlan
}
