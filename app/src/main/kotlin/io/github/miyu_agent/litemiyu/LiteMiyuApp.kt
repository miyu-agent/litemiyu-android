package io.github.miyu_agent.litemiyu

import android.app.Application
import android.os.SystemClock
import android.util.Log
import java.io.File
import io.github.miyu_agent.litemiyu.acp.Implementation
import io.github.miyu_agent.litemiyu.engine.AndroidCore
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.LocalFailure
import io.github.miyu_agent.litemiyu.engine.pictureLimits
import io.github.miyu_agent.litemiyu.engine.WorkDirs
import io.github.miyu_agent.litemiyu.engine.defaultDirChanged
import io.github.miyu_agent.litemiyu.engine.switchTo
import io.github.miyu_agent.litemiyu.linux.LinuxHub
import io.github.miyu_agent.litemiyu.media.AttachStore
import io.github.miyu_agent.litemiyu.media.Attacher
import io.github.miyu_agent.litemiyu.media.Incoming
import io.github.miyu_agent.litemiyu.media.Shared
import io.github.miyu_agent.litemiyu.platform.AppLanguage
import io.github.miyu_agent.litemiyu.platform.AppearanceStore
import io.github.miyu_agent.litemiyu.platform.AssetSkills
import io.github.miyu_agent.litemiyu.platform.AssetTools
import io.github.miyu_agent.litemiyu.platform.AttentionNotifier
import io.github.miyu_agent.litemiyu.platform.BatteryAccess
import io.github.miyu_agent.litemiyu.platform.FileAccess
import io.github.miyu_agent.litemiyu.platform.GitHubLatest
import io.github.miyu_agent.litemiyu.platform.PrefsUpdateStore
import io.github.miyu_agent.litemiyu.platform.UpdateCheck
import io.github.miyu_agent.litemiyu.platform.HintPrefs
import io.github.miyu_agent.litemiyu.platform.LanguageSync
import io.github.miyu_agent.litemiyu.platform.LastSession
import io.github.miyu_agent.litemiyu.platform.Visibility
import io.github.miyu_agent.litemiyu.platform.Notices
import io.github.miyu_agent.litemiyu.platform.NotifyAccess
import io.github.miyu_agent.litemiyu.platform.OnboardingProgress
import io.github.miyu_agent.litemiyu.platform.WorkKeeper
import io.github.miyu_agent.litemiyu.platform.Platform
import io.github.miyu_agent.litemiyu.ui.Navigator
import io.github.miyu_agent.litemiyu.ui.Page
import io.github.miyu_agent.litemiyu.ui.chat.SessionViews
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import io.github.miyu_agent.litemiyu.engine.backToMain

/** 持有 [Engine]（进程里只有一个，不随页面重建）、[Platform]（文件权限、工作目录、通知）和一轮在跑时的 [WorkKeeper]。 */
class LiteMiyuApp : Application() {
    lateinit var engine: Engine
        private set
    lateinit var platform: Platform
        private set

    /** 现在在哪一页：放在这里，转屏、Activity 重建以后还在原来那一页。 */
    val navigator = Navigator()

    /** 每个会话在对话页上滚到哪、展开了哪几段：放在这里，页面重建（没在 configChanges 里的配置变化）以后还在（docs/02 第二十七节）。 */
    val sessionViews = SessionViews()

    private val main = MainScope()

    // 应用的字（通知、设置页上应用自己认出来的失败……）照 AppLanguage 定下来的那一种（docs/04-多语言.md）
    private val localized = arrayOfNulls<Pair<java.util.Locale, android.content.res.Resources>>(1)

    override fun getResources(): android.content.res.Resources = AppLanguage.resources(this, super.getResources(), localized)

    /** 检查更新记下来的几样；debug 包临时换现在的版本时要用（[debugAppVersion]）。 */
    private lateinit var updateStore: PrefsUpdateStore

    /** 只在 debug 包里：把现在的版本临时当成 [version]（空的取消），清掉上次查的记录，回到前台时照新装的一样查（实测「有新版」用）。 */
    fun debugAppVersion(version: String) {
        if (!BuildConfig.DEBUG) return
        updateStore.debugVersion(version)
        platform.updates.reload()
    }

    /** 一轮在跑时的唤醒锁和前台服务（[WorkKeeper]）。Engine 照旧在这里，服务只是标记。 */
    private lateinit var keeper: WorkKeeper

    /** 应用在不在前台；不在前台时要人回应、一轮结束发通知（[AttentionNotifier]）。 */
    private val visibility = Visibility()
    private lateinit var notifier: AttentionNotifier

    /**
     * 点了通知回到应用：回到对话页；通知是别的会话的就切过去（会话列表里还没有它的，照编号切）。在主线程上调。
     */
    fun openFromNotice(sessionId: String?) {
        navigator.home()
        if (sessionId == null || sessionId == engine.open.value.sessionId) return
        engine.switchTo(sessionId)
    }

    /**
     * 别的应用分享来的（docs/02 第七节第 6 条「别的路」）：落到正在看的会话的输入框（应用没开着的，开到上次的会话，同平常打开）。
     * 字接在输入框里已有的字后面（[Attacher.offerText]），图、文件进附件区（[Attacher.addIncoming]：图当场拷进应用自己的缓存再编，
     * 文件拷进这个会话的工作目录的「附件」），都不自己发出去。首次引导没走完的先走引导，东西留在附件区、输入框的那一份里，走完回到
     * 对话页就在。看着子代理的对话的回到主会话（子代理那一页没有输入框）。在主线程上调。
     */
    fun receiveShare(shared: Shared) {
        if (!navigator.has(Page.Onboarding)) navigator.home()
        engine.backToMain()
        val a = platform.attacher
        // 太长的字（[Incoming.isLongText]）不进输入框，转成一个文本附件，同文件拷进工作目录
        val longText = shared.text?.takeIf(Incoming::isLongText)
        if (longText == null) shared.text?.let(a::offerText)
        // 图当场打开、拷（不用工作目录）
        if (shared.pictures.isNotEmpty()) a.addIncoming(shared.pictures, emptyList(), "")
        if (shared.files.isEmpty() && longText == null) return
        // 文件拷进会话的工作目录：刚起来的应用还没开好会话（不知道工作目录）时等一会儿，等不到的照新会话的默认目录
        main.launch {
            val cwd = engine.open.value.cwd.ifEmpty {
                withTimeoutOrNull(SHARE_WAIT_MS) { engine.open.first { it.cwd.isNotEmpty() }.cwd } ?: platform.workDirs.defaultDir().path
            }
            // 附件收不下了：字照常进输入框
            if (longText != null && !a.addText(longText, cwd)) a.offerText(longText)
            if (shared.files.isNotEmpty()) a.addIncoming(emptyList(), shared.files, cwd)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // 界面语言最先定：起核心时要告诉核心（AndroidCore）、页面起来时要用
        AppLanguage.init(this)
        val paths = CorePaths(File(applicationInfo.nativeLibraryDir), filesDir, cacheDir)
        val files = FileAccess(this)
        val workDirs = WorkDirs(paths) { files.usableRoot() }
        val attachStore = AttachStore(contentResolver, File(cacheDir, "attach"))
        val attacher = Attacher(attachStore) { Log.i(TAG, it) }
        // 上次留下的图（没发的、发过的、相机的、网上的）清掉；在后台线程上，不拖慢启动。
        Thread({ attachStore.clearLeftovers() }, "attach-clean").start()
        val appearance = AppearanceStore(this)
        updateStore = PrefsUpdateStore(this)
        val updates = UpdateCheck(updateStore, updateStore::current, System::currentTimeMillis, GitHubLatest.abis(), GitHubLatest::fetch)
        platform = Platform(files, workDirs, NotifyAccess(this), BatteryAccess(this), OnboardingProgress(this), HintPrefs(this), attacher, appearance, LinuxHub(this, main), updates)
        appearance.start(main)
        platform.linux.start()
        engine = Engine(
            launcher = AndroidCore(paths, bundled(paths)),
            workDir = { workDirs.defaultDir().path },
            resolveDir = workDirs::resolve,
            clientInfo = Implementation("litemiyu-android", "LiteMiyu", BuildConfig.VERSION_NAME),
            log = { Log.i(TAG, it) },
            realtime = SystemClock::elapsedRealtime,
            isForeground = { visibility.foreground.value },
            discard = attacher::discardFiles,
        )
        // 附上的图缩到这个核心握手给的上限以内
        attachStore.limits = { engine.core.value.pictureLimits() }
        // 回到上次正在看的会话；正在看的换了就记下来
        val last = LastSession(this)
        // 设置页上应用自己认出来的失败（核心退出了、回答读不懂）照界面语言写，不给人看英文的异常名
        engine.settings.localText = { f ->
            getString(
                when (f) {
                    LocalFailure.CORE_GONE -> R.string.settings_core_gone
                    LocalFailure.BAD_REPLY -> R.string.settings_bad_reply
                },
            )
        }
        engine.start(last.read())
        main.launch { engine.open.map { it.sessionId }.distinctUntilChanged().collect { id -> if (id != null) last.write(id) } }
        followFileAccess(files, workDirs)
        // 换了语言（系统的、人选的、核心声明的变了）：通知渠道的名字（系统设置的通知页里看得见）照新的语言重写（同一个编号再建一次只改名字）
        // （UNDISPATCHED：第一次当场建好，前台服务、通知用得着以前就在）
        main.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { AppLanguage.current.collect { Notices.createChannels(this@LiteMiyuApp) } }
        keeper = WorkKeeper(this, engine, platform.linux, main) { Log.i(TAG, it) }
        registerActivityLifecycleCallbacks(visibility)
        // 检查更新（docs/02 第三十六节）：应用起来、回到前台时，距上次满 24 小时、开关开着才去 GitHub 要一次；查不成的不出声
        main.launch { visibility.foreground.collect { if (it) updates.autoCheck() } }
        notifier = AttentionNotifier(this, engine, visibility, main) { Log.i(TAG, it) }
        // 应用的语言变了（系统设置里另选了应用语言、跟随系统时系统语言变了）：写回核心的 ui.language，核心闲着时不出声地重起（docs/02 第二十六节）
        val onChat = snapshotFlow { navigator.page == Page.Chat }
        LanguageSync(this, engine, visibility.foreground, onChat) { Log.i(TAG, it) }.start(main)
    }

    /** 配置变了（系统语言、系统设置里的应用语言）：界面语言重算一次（[AppLanguage.refresh]），在别的回调（[LanguageSync]）之前。 */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        AppLanguage.refresh()
        super.onConfigurationChanged(newConfig)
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

    /** 起核心以前放好随应用带的东西：技能（[AssetSkills]）、工具（[AssetTools]，`web`）。每个进程各一次。 */
    private fun bundled(paths: CorePaths): () -> Unit {
        val skills = AssetSkills(assets, paths.litemiyuHome, paths.files)
        val tools = AssetTools(assets, paths.bundledTools)
        return {
            skills.installOnce()
            tools.installOnce()
        }
    }

    companion object {
        const val TAG = "LiteMiyu"

        /** 分享来的文件等会话开好（知道工作目录）最多等多久。 */
        private const val SHARE_WAIT_MS = 8_000L
    }
}
