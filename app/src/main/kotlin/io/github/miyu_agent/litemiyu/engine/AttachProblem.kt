package io.github.miyu_agent.litemiyu.engine

/**
 * 一轮因为附件没发出去的原因（docs/02 第七节第 6 条）。核心经 ACP 回的话是「消息未发送：attachment_too_big」这样直接拼着原因码
 * （litemiyu2 `cli/acp/session.rs` 用 `unsent` 那一句拼 `AttachError::code`，没有翻译成人话），应用照码换成自己的一句。
 * 附件的文件在应用这头就读不了的，分类是 [Engine.ATTACHMENT_UNREADABLE]。
 */
enum class AttachProblem(val code: String) {
    TOO_BIG("attachment_too_big"),

    /** GIF、WebP 一边超过 2000 像素、核心缩不了（核心 IM-1 起；应用自己发的这两种先缩好了，旧会话里存着的重发时才会碰到）。 */
    UNSHRINKABLE("attachment_unshrinkable"),
    NOT_IMAGE("attachment_not_image"),
    UNREADABLE("attachment_unreadable");

    companion object {
        /** 这一轮的出错（[message] 是核心的话，[errorClass] 是分类）是不是附件的问题。 */
        fun of(message: String, errorClass: String?): AttachProblem? {
            if (errorClass == Engine.ATTACHMENT_UNREADABLE) return UNREADABLE
            return entries.firstOrNull { p -> message.trimEnd().endsWith(p.code) }
        }
    }
}
