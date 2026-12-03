package io.github.miyu_agent.litemiyu.platform

import java.util.Locale

/** 帮助页「保持后台运行」按品牌写的几家（各家放行后台运行的开关名字、位置都不一样）。 */
enum class Vendor { VIVO, HONOR, HUAWEI, XIAOMI, OPPO, OTHER }

/** 从 `Build.MANUFACTURER`、`Build.BRAND` 认品牌。不碰 Android，JVM 测试守着。 */
object Vendors {
    fun of(manufacturer: String?, brand: String?): Vendor {
        val names = listOfNotNull(manufacturer, brand).map { it.trim().lowercase(Locale.ROOT) }
        fun any(vararg keys: String) = names.any { n -> keys.any { n == it || n.startsWith(it) } }
        return when {
            any("vivo", "iqoo") -> Vendor.VIVO
            // 荣耀先认：从华为分出来以前的荣耀手机 MANUFACTURER 是 HUAWEI、BRAND 是 HONOR，系统是 EMUI，照华为写。
            names.firstOrNull() == "honor" -> Vendor.HONOR
            any("huawei") -> Vendor.HUAWEI
            any("honor") -> Vendor.HONOR
            any("xiaomi", "redmi", "poco") -> Vendor.XIAOMI
            any("oppo", "oneplus", "realme") -> Vendor.OPPO
            else -> Vendor.OTHER
        }
    }

    /** 帮助页上的先后：这台手机的品牌在最前面，别的照固定的次序。 */
    fun order(mine: Vendor): List<Vendor> {
        val all = listOf(Vendor.VIVO, Vendor.HONOR, Vendor.HUAWEI, Vendor.XIAOMI, Vendor.OPPO)
        return if (mine == Vendor.OTHER) all else listOf(mine) + (all - mine)
    }
}
