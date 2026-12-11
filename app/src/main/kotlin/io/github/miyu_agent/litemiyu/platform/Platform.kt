package io.github.miyu_agent.litemiyu.platform

import io.github.miyu_agent.litemiyu.engine.WorkDirs
import io.github.miyu_agent.litemiyu.linux.LinuxHub
import io.github.miyu_agent.litemiyu.media.Attacher

/**
 * 页面要用的、和系统打交道的那几样（文件权限、工作目录、发通知的权限、电池优化、首次引导走到哪了、外观的偏好和壁纸的颜色、检查更新）。和 Engine 一样由 Application
 * 持有，不随页面重建。逻辑照旧在核心里；这里只有 Android 自己的事：权限、系统的设置页、应用自己的小记录。
 */
class Platform(
    val files: FileAccess,
    val workDirs: WorkDirs,
    val notify: NotifyAccess,
    val battery: BatteryAccess,
    val onboarding: OnboardingProgress,
    val hints: HintPrefs,
    /** 输入框上面的附件区（选了的图、文件）。 */
    val attacher: Attacher,
    val appearance: AppearanceStore,
    /** Linux 环境：装了哪些、在装的、开关（docs/03）。 */
    val linux: LinuxHub,
    /** 检查更新（docs/02 第三十六节）。 */
    val updates: UpdateCheck,
)
