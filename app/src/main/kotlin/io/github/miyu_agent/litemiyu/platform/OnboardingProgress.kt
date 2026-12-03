package io.github.miyu_agent.litemiyu.platform

import android.content.Context
import io.github.miyu_agent.litemiyu.engine.OnbStep

/**
 * 首次引导走到哪了：人走过的步骤（点了下一步或者跳过）和走没走完。是界面自己的小事，记在应用自己的 SharedPreferences 里
 * （不是核心的配置）；中途退出再进来时，做过的不重做（[io.github.miyu_agent.litemiyu.engine.OnboardingPlan]）。
 */
class OnboardingProgress(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    val seen: Set<OnbStep>
        get() = prefs.getStringSet(KEY_SEEN, emptySet()).orEmpty().mapNotNullTo(HashSet()) { name ->
            OnbStep.entries.firstOrNull { it.name == name }
        }

    val finished: Boolean get() = prefs.getBoolean(KEY_FINISHED, false)

    fun markSeen(step: OnbStep) {
        prefs.edit().putStringSet(KEY_SEEN, (seen + step).mapTo(HashSet()) { it.name }).apply()
    }

    fun markFinished() {
        prefs.edit().putBoolean(KEY_FINISHED, true).apply()
    }

    companion object {
        private const val PREFS = "ui"
        private const val KEY_SEEN = "onboarding_seen"
        private const val KEY_FINISHED = "onboarding_finished"
    }
}
