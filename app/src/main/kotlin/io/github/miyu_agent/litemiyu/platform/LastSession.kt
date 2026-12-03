package io.github.miyu_agent.litemiyu.platform

import android.content.Context

/**
 * 上次正在看的会话的编号（应用自己的 SharedPreferences，不是核心的配置）：启动时回到它（[io.github.miyu_agent.litemiyu.engine.Engine.start]）。
 * 手机上进程在后台随时会被系统收掉，切回来应当还是刚才的对话。
 */
class LastSession(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun read(): String? = prefs.getString(KEY, null)

    fun write(id: String) {
        if (prefs.getString(KEY, null) != id) prefs.edit().putString(KEY, id).apply()
    }

    private companion object {
        const val PREFS = "ui"
        const val KEY = "last_session"
    }
}
