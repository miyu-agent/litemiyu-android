package io.github.miyu_agent.litemiyu.acp

// 规范里那些「字符串取值有一张表、以后还会加」的格子。做成包一个字符串的值类：认得的有常量，不认得的照原文留着，
// 不丢、不崩。比较用 ==，显示原文用 wire。

/** 工具的种类（编辑器照它挑图标）。核心只发 read、edit、execute、other。 */
@JvmInline
value class ToolKind(val wire: String) {
    companion object {
        val READ = ToolKind("read")
        val EDIT = ToolKind("edit")
        val DELETE = ToolKind("delete")
        val MOVE = ToolKind("move")
        val SEARCH = ToolKind("search")
        val EXECUTE = ToolKind("execute")
        val THINK = ToolKind("think")
        val FETCH = ToolKind("fetch")
        val SWITCH_MODE = ToolKind("switch_mode")
        val OTHER = ToolKind("other")
    }
}

/** 工具调用的状态。核心四种都发：先 in_progress（要确认的先 pending），做完 completed，出错、被拒、打断 failed。 */
@JvmInline
value class ToolCallStatus(val wire: String) {
    companion object {
        val PENDING = ToolCallStatus("pending")
        val IN_PROGRESS = ToolCallStatus("in_progress")
        val COMPLETED = ToolCallStatus("completed")
        val FAILED = ToolCallStatus("failed")
    }
}

/** 一轮为什么停下。核心只回 end_turn、cancelled、max_turn_requests；一轮出错不回停下的原因，回 JSON-RPC 错误。 */
@JvmInline
value class StopReason(val wire: String) {
    companion object {
        val END_TURN = StopReason("end_turn")
        val MAX_TOKENS = StopReason("max_tokens")
        val MAX_TURN_REQUESTS = StopReason("max_turn_requests")
        val REFUSAL = StopReason("refusal")
        val CANCELLED = StopReason("cancelled")
    }
}

/** 权限确认的选项种类。核心只给 allow_once、reject_once。 */
@JvmInline
value class PermissionOptionKind(val wire: String) {
    companion object {
        val ALLOW_ONCE = PermissionOptionKind("allow_once")
        val ALLOW_ALWAYS = PermissionOptionKind("allow_always")
        val REJECT_ONCE = PermissionOptionKind("reject_once")
        val REJECT_ALWAYS = PermissionOptionKind("reject_always")
    }
}

/** 提示（notice）的轻重。核心只发 warning。 */
@JvmInline
value class NoticeSeverity(val wire: String) {
    companion object {
        val INFO = NoticeSeverity("info")
        val WARNING = NoticeSeverity("warning")
        val ERROR = NoticeSeverity("error")
    }
}

/** 一次压缩的状态。 */
@JvmInline
value class CompactionStatus(val wire: String) {
    companion object {
        val IN_PROGRESS = CompactionStatus("in_progress")
        val COMPLETED = CompactionStatus("completed")
        val FAILED = CompactionStatus("failed")
        val CANCELLED = CompactionStatus("cancelled")
    }
}
