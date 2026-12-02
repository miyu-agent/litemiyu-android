package io.github.miyu_agent.litemiyu.platform

import java.io.File

/**
 * 读写共享存储要哪一种权限，和几条不碰 Android 接口的小规则（JVM 单元测试测它们）。
 *
 * - Android 11（API 30）起：「所有文件访问权限」（`MANAGE_EXTERNAL_STORAGE`），在系统的授权页上打开，
 *   用 `Environment.isExternalStorageManager()` 判断。
 * - Android 7～10（API 24～29）：运行时权限 `READ_EXTERNAL_STORAGE`、`WRITE_EXTERNAL_STORAGE`；API 29 另要清单里的
 *   `requestLegacyExternalStorage`，不然拿到权限也只能看到媒体文件。
 */
enum class StorageGrant {
    ALL_FILES,
    RUNTIME;

    companion object {
        const val ALL_FILES_SINCE = 30

        fun forSdk(sdk: Int): StorageGrant = if (sdk >= ALL_FILES_SINCE) ALL_FILES else RUNTIME

        /** Android 7～10 要申请的两项运行时权限。 */
        val RUNTIME_PERMISSIONS = arrayOf(
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
        )
    }
}

object StorageRules {
    /**
     * 从应用在共享存储上的目录（`getExternalFilesDir`，形如 `<根>/Android/data/<包名>/files`）推出共享存储的根。
     * Android 10 以前取根只有这个不过时的办法（`Environment.getExternalStorageDirectory` 在 API 29 起标为过时）。
     * 形状对不上时交回 null。
     */
    fun rootFromAppDir(appDir: File): File? {
        val path = appDir.path
        val at = path.indexOf("/Android/data/")
        return if (at > 0) File(path.substring(0, at)) else null
    }
}
