package io.github.miyu_agent.litemiyu

import android.app.Application
import android.util.Log
import java.io.File
import io.github.miyu_agent.litemiyu.acp.Implementation
import io.github.miyu_agent.litemiyu.engine.AndroidCore
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.WorkDirs
import io.github.miyu_agent.litemiyu.ui.Navigator

/** 持有 [Engine]（进程里只有一个，不随页面重建）。以后加前台服务时由服务持有它。 */
class LiteMiyuApp : Application() {
    lateinit var engine: Engine
        private set

    /** 现在在哪一页：放在这里，转屏、Activity 重建以后还在原来那一页。 */
    val navigator = Navigator()

    override fun onCreate() {
        super.onCreate()
        val paths = CorePaths(File(applicationInfo.nativeLibraryDir), filesDir, cacheDir)
        val workDirs = WorkDirs(paths)
        engine = Engine(
            launcher = AndroidCore(paths),
            workDir = { workDirs.defaultDir().path },
            resolveDir = workDirs::resolve,
            clientInfo = Implementation("litemiyu-android", "LiteMiyu", BuildConfig.VERSION_NAME),
            log = { Log.i(TAG, it) },
        )
        engine.start()
    }

    companion object {
        const val TAG = "LiteMiyu"
    }
}
