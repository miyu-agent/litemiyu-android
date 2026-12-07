package io.github.miyu_agent.litemiyu.platform

import android.app.LocaleManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import io.github.miyu_agent.litemiyu.engine.CoreLocale
import io.github.miyu_agent.litemiyu.engine.CoreStatus
import io.github.miyu_agent.litemiyu.engine.Engine
import io.github.miyu_agent.litemiyu.engine.relaunchQuietly
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 应用的语言和核心说的语言对上（docs/02 第二十六节，判断在 [LanguagePlan]；界面语言只在 [AppLanguage] 定，docs/04-多语言.md）。
 * 只在这几个时候查，不定时去查：核心每连上一次（核心声明的语言交给 [AppLanguage]）、应用回到前台、应用的配置变了（系统设置里改了「应用语言」、
 * 跟随系统时系统语言变了，[ComponentCallbacks]）、界面语言变了（[AppLanguage.current]），和设置那边读到、写完 `ui.language` 的时候。
 *
 * 查：读核心的 `ui.language`，和应用现在的语言不一样的当场写（[io.github.miyu_agent.litemiyu.engine.SettingsHub.set]，同设置「通用」里改）。
 * 正在跑的核心说的不是这种语言的，等写好、人回到对话页、核心闲下来，不出声地重起它（[relaunchQuietly]：正在看的会话原地重放、不出「正在载入」，
 * 不弹提示）。核心不带设置扩展、没有这一项的不管。
 *
 * @param onChat 人在不在对话页（在设置、首次引导这些页里填东西时不重起，等回到对话页）。
 */
class LanguageSync(
    private val context: Context,
    private val engine: Engine,
    private val foreground: StateFlow<Boolean>,
    private val onChat: Flow<Boolean>,
    private val log: (String) -> Unit,
) {
    private val plan = LanguagePlan()
    private val lock = Mutex()

    /** 要重起成哪种语言（[LanguagePlan.wanted]，给下面等闲下来的那一段看）。 */
    private val wanted = MutableStateFlow<String?>(null)
    private val configChanged = MutableStateFlow(0)
    private var chatShown = true

    fun start(scope: CoroutineScope) {
        val hub = engine.settings
        // 每连上一次（起核心、不出声地重起）：它说什么语言重新算；它声明的语言交给 AppLanguage（界面语言可能因此变，下面那一段再查）
        scope.launch {
            engine.connections.filter { it > 0 }.collect {
                lock.withLock { plan.connected() }
                wanted.value = null
                val declared = (engine.core.value as? CoreStatus.Ready)?.languages
                if (AppLanguage.coreDeclared(declared?.languages)) log("core languages ${declared?.languages}: app language now ${AppLanguage.current.value}")
                check()
            }
        }
        // 界面语言变了（人在设置里改了、Android 12 及以下没有配置变化；核心声明的变了；debug 的开关）
        scope.launch { AppLanguage.current.drop(1).collect { check() } }
        // 回到前台、配置变了
        scope.launch {
            combine(foreground, configChanged) { fg, n -> if (fg) n else -1 }
                .distinctUntilChanged()
                .filter { it >= 0 }
                .collect { check() }
        }
        context.registerComponentCallbacks(object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                configChanged.value++
            }

            @Deprecated("系统的旧回调")
            override fun onLowMemory() = Unit
        })
        // 设置那边：读到了这一项、写完了（值变了）、手上的操作完了（刚才没写成的再写）
        scope.launch {
            hub.state.map { s -> Triple(s.supported, s.items?.firstOrNull { it.key == LanguageRule.KEY }?.value, s.busy == null) }
                .distinctUntilChanged()
                .collect { check(load = false) }
        }
        // 要重起的：写好了、人在对话页、核心闲下来的那一刻重起。核心闲不闲以 Engine 自己的判断为准（[relaunchQuietly] 里再看一遍），
        // 这里的几样只是叫醒的时机：会话的标记（在跑、在等人、循环、后台任务）、正在看的会话（子代理、载入、撤回）、在哪一页、设置在不在忙。
        scope.launch {
            val shown = engine.open.map { Triple(it.agent != null, it.running || it.replaying || it.reverting, it.sessionId) }.distinctUntilChanged()
            combine(wanted, engine.activity, shown, onChat, hub.state.map { it.busy == null }) { w, a, s, chat, free ->
                chatShown = chat
                // 哪一样变了都要再看一遍（从子代理回到主会话时只有 s 变）
                if (w == null) null else listOf(w, a, s, chat, free)
            }
                .distinctUntilChanged()
                .collect { if (it != null) tryRelaunch() }
        }
    }

    private suspend fun check(load: Boolean = true) {
        lock.withLock {
            val hub = engine.settings
            val s = hub.state.value
            if (s.supported != true) return@withLock log("language check skipped: settings ${s.supported}")
            val items = s.items
            if (items == null) {
                // 读回来以后上面那一段会再叫一次
                if (load) hub.loadItems()
                return@withLock
            }
            val item = items.firstOrNull { it.key == LanguageRule.KEY } ?: return@withLock
            AppLanguage.refresh()
            val tags = appTags()
            val ui = AppLanguage.current.value
            val write = plan.check(
                item.value, item.default, CoreLocale.launched, tags, CoreLocale.lang(ui), busy = s.busy != null,
                core = AppLanguage.core(), choices = item.choices.map { it.value },
                declared = (engine.core.value as? CoreStatus.Ready)?.languages?.language,
            )
            log("language check: config ${item.value ?: item.default}, app [$tags], ui $ui, core speaks ${plan.spoken}, relaunch for ${plan.wanted}")
            if (write != null && (item.choices.isEmpty() || item.choices.any { it.value == write })) {
                log("ui.language ${item.value ?: item.default} -> $write (app language; core speaks ${plan.spoken})")
                hub.set(LanguageRule.KEY, write)
            }
            wanted.value = plan.wanted
        }
        tryRelaunch()
    }

    private suspend fun tryRelaunch() {
        lock.withLock {
            if (!plan.ready(chatShown, busy = engine.settings.state.value.busy != null)) return@withLock
            val to = plan.wanted
            if (!engine.relaunchQuietly()) return@withLock
            log("core relaunched for language $to (was ${plan.spoken})")
            plan.relaunched()
            wanted.value = null
        }
    }

    /**
     * 应用自己选的语言：Android 13 起是系统的「应用语言」（设置里、系统设置里改的都在这），以下是 [AppLanguage] 记的；和系统给应用的配置
     * 对不上时（刚换，系统记着的还没跟上）以配置里的为准（[LanguageRule.appTags]；配置是系统给的那一份，不是照界面语言换过的）。
     */
    private fun appTags(): String? {
        val saved = if (Build.VERSION.SDK_INT >= 33) {
            context.getSystemService(LocaleManager::class.java)?.applicationLocales?.toLanguageTags()
        } else {
            AppLanguage.savedTag(context)
        }
        val shown = AppLanguage.systemConfig(context).locales[0].toLanguageTag()
        val system = Resources.getSystem().configuration.locales[0].toLanguageTag()
        // 人刚在应用的设置里选的：配置跟上以前以它为准；记着的已经不是它（又在系统设置里改了）或者跟上了就不再管
        AppLanguage.chosenHere?.let { pending ->
            if (saved.orEmpty() != pending || LanguageRule.caughtUp(pending, shown, system)) AppLanguage.chosenHere = null else return pending
        }
        return LanguageRule.appTags(saved, shown, system, systemRecord = Build.VERSION.SDK_INT >= 33)
    }
}
