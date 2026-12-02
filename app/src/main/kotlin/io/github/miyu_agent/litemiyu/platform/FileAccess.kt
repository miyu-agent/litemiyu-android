package io.github.miyu_agent.litemiyu.platform

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.Settings
import io.github.miyu_agent.litemiyu.CorePaths
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 共享存储的权限和根目录（[StorageGrant] 说哪个版本要哪一种权限）。[granted] 由 [refresh] 更新：应用回到前台时、
 * 运行时权限的对话框关掉以后调。
 */
class FileAccess(private val context: Context) {
    val mode: StorageGrant = StorageGrant.forSdk(Build.VERSION.SDK_INT)

    private val _granted = MutableStateFlow(check())
    val granted: StateFlow<Boolean> = _granted.asStateFlow()

    /** 重新查一次权限，交回现在有没有。 */
    fun refresh(): Boolean = check().also { _granted.value = it }

    private fun check(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            StorageGrant.RUNTIME_PERMISSIONS.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        }

    /**
     * 共享存储的根（真实路径，例如 `/storage/emulated/0`），取不到（没挂载）时 null。用系统的接口取，不写死 `/sdcard`
     * （`/sdcard` 是一串符号链接，交给核心的路径要真实路径）。
     */
    fun sharedRoot(): File? {
        val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            context.getSystemService(StorageManager::class.java)?.primaryStorageVolume?.directory
        } else {
            context.getExternalFilesDir(null)?.let(StorageRules::rootFromAppDir)
        }
        return dir?.let(CorePaths::real)
    }

    /** 有权限时的共享存储的根；没有权限、取不到时 null（新会话退回应用私有的目录）。 */
    fun usableRoot(): File? = if (refresh()) sharedRoot() else null

    /**
     * Android 11 起去系统的「所有文件访问权限」页：先开本应用那一页，没有就开总的列表页。两个都没有（有的精简系统）
     * 交回 false。
     */
    fun openAllFilesPage(from: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return openAppDetails(from)
        val pkg = Uri.parse("package:" + context.packageName)
        return start(from, Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg)) ||
            start(from, Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
    }

    /** 系统标准的「应用信息」页（运行时权限被拒了、不再询问时，后台被限制时从这里打开）。 */
    fun openAppDetails(from: Context): Boolean =
        start(from, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))

    /** 从 [from]（页面上的 Activity）打开系统的一页；找不到这一页时交回 false。 */
    fun start(from: Context, intent: Intent): Boolean = try {
        if (from !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        from.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
