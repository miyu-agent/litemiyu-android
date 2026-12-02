package io.github.miyu_agent.litemiyu.platform

/** 通知的几条判断（不碰 Android 的接口，JVM 单元测试测它们）。 */
object NoticeRules {
    /** Android 13（API 33）起发通知要运行时权限 POST_NOTIFICATIONS。 */
    const val PERMISSION_SINCE = 33

    /**
     * 要不要在对话页上问一句「允许发通知」：Android 13 起、还没有权限、没问过，并且这一轮刚开始（第一次要用到的时候，
     * 应用在前台）。用户不给也照样能用，只是没有通知；问过一次就不再问（设置里的「保持后台运行」页还能去开）。
     */
    fun shouldAsk(sdk: Int, granted: Boolean, asked: Boolean, running: Boolean): Boolean =
        sdk >= PERMISSION_SINCE && running && !granted && !asked
}
