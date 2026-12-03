package io.github.miyu_agent.litemiyu.platform

/** 通知的几条判断（不碰 Android 的接口，JVM 单元测试测它们）。 */
object NoticeRules {
    /** Android 13（API 33）起发通知要运行时权限 POST_NOTIFICATIONS。 */
    const val PERMISSION_SINCE = 33

    /**
     * 要不要在对话页上问一句「允许发通知」：Android 13 起、还没有权限、没问过，并且刚做完一轮、现在没在跑（[turnEnded]）。
     * 不在一轮跑着的时候问：那时人在看 AI 干活，一张卡片插在对话和运行状态行之间很突兀；做完一轮以后，用过一次、知道任务会跑一阵子，
     * 再问「下次在后台时要不要通知你」最自然，提示条贴着输入框，不挡对话。用户不给也照样能用，只是没有通知；问过一次就不再问
     * （设置里的「保持后台运行」页还能去开）。
     */
    fun shouldAsk(sdk: Int, granted: Boolean, asked: Boolean, turnEnded: Boolean): Boolean =
        sdk >= PERMISSION_SINCE && turnEnded && !granted && !asked
}
