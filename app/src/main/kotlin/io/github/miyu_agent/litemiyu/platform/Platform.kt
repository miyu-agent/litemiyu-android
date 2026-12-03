package io.github.miyu_agent.litemiyu.platform

import io.github.miyu_agent.litemiyu.engine.WorkDirs

/**
 * 页面要用的、和系统打交道的那几样（文件权限、工作目录、发通知的权限、电池优化）。和 Engine 一样由 Application 持有，不随页面重建。
 * 逻辑照旧在核心里；这里只有 Android 自己的事：权限、系统的设置页。
 */
class Platform(val files: FileAccess, val workDirs: WorkDirs, val notify: NotifyAccess, val battery: BatteryAccess)
