package io.github.miyu_agent.litemiyu

import android.app.Application
import android.util.Log
import java.io.File
import io.github.miyu_agent.litemiyu.acp.Implementation
import io.github.miyu_agent.litemiyu.engine.AndroidCore
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.WorkDirs
import io.github.miyu_agent.litemiyu.engine.defaultDirChanged
import io.github.miyu_agent.litemiyu.platform.FileAccess
import io.github.miyu_agent.litemiyu.platform.Notices
import io.github.miyu_agent.litemiyu.platform.NotifyAccess
import io.github.miyu_agent.litemiyu.platform.WorkKeeper
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.ui.Navigator
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/** 持有 [Engine]（进程里只有一个，不随页面重建）、[Platform]（文件权限、工作目录、通知）和一轮在跑时的 [WorkKeeper]。 */
class LiteMiyuApp : Application() {
    lateinit var engine: Engine
        private set
    lateinit var platform: Platform
        private set

    /** 现在在哪一页：放在这里，转屏、Activity 重建以后还在原来那一页。 */
    val navigator = Navigator()

    private val main = MainScope()

    /** 一轮在跑时的唤醒锁和前台服务（[WorkKeeper]）。Engine 照旧在这里，服务只是标记。 */
    private lateinit var keeper: WorkKeeper

    override fun onCreate() {
        super.onCreate()
        val paths = CorePaths(File(applicationInfo.nativeLibraryDir), filesDir, cacheDir)
        val files = FileAccess(this)
        val workDirs = WorkDirs(paths) { files.usableRoot() }
        platform = Platform(files, workDirs, NotifyAccess(this))
        engine = Engine(
            launcher = AndroidCore(paths),
            workDir = { workDirs.defaultDir().path },
            resolveDir = workDirs::resolve,
            clientInfo = Implementation("litemiyu-android", "LiteMiyu", BuildConfig.VERSION_NAME),
            log = { Log.i(TAG, it) },
        )
        engine.start()
        followFileAccess(files, workDirs)
        Notices.createChannels(this)
        keeper = WorkKeeper(this, engine, main) { Log.i(TAG, it) }
    }

    /** 文件权限给了、收回了：还空着的会话从旧的默认目录换到新的（[defaultDirChanged]）。 */
    private fun followFileAccess(files: FileAccess, workDirs: WorkDirs) {
        main.launch {
            var last = files.granted.value
            files.granted.collect { granted ->
                if (granted == last) return@collect
                last = granted
                val from = if (granted) workDirs.privateDir.path
                else files.sharedRoot()?.let { File(it, WorkDirs.FOLDER).path } ?: return@collect
                engine.defaultDirChanged(from)
            }
        }
    }

    companion object {
        const val TAG = "LiteMiyu"
    }
}
