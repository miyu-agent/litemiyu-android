package io.github.miyu_agent.litemiyu.platform

import org.junit.Assert.assertEquals
import org.junit.Test

/** 帮助页按品牌排先后：认品牌、这一家放最前。 */
class VendorsTest {
    @Test
    fun recognizesTheMakers() {
        assertEquals(Vendor.VIVO, Vendors.of("vivo", "vivo"))
        assertEquals(Vendor.VIVO, Vendors.of("vivo", "iQOO"))
        assertEquals(Vendor.HONOR, Vendors.of("HONOR", "HONOR"))
        // 分出来以前的荣耀：厂商写华为，系统是 EMUI，照华为写。
        assertEquals(Vendor.HUAWEI, Vendors.of("HUAWEI", "HONOR"))
        assertEquals(Vendor.HUAWEI, Vendors.of("HUAWEI", "HUAWEI"))
        assertEquals(Vendor.XIAOMI, Vendors.of("Xiaomi", "Redmi"))
        assertEquals(Vendor.XIAOMI, Vendors.of("Xiaomi", "POCO"))
        assertEquals(Vendor.OPPO, Vendors.of("OPPO", "OPPO"))
        assertEquals(Vendor.OPPO, Vendors.of("OnePlus", "OnePlus"))
        assertEquals(Vendor.OPPO, Vendors.of("realme", "realme"))
        assertEquals(Vendor.OTHER, Vendors.of("Google", "google"))
        assertEquals(Vendor.OTHER, Vendors.of(null, null))
    }

    @Test
    fun theDevicesMakerComesFirst() {
        assertEquals(listOf(Vendor.XIAOMI, Vendor.VIVO, Vendor.HONOR, Vendor.HUAWEI, Vendor.OPPO), Vendors.order(Vendor.XIAOMI))
        assertEquals(listOf(Vendor.VIVO, Vendor.HONOR, Vendor.HUAWEI, Vendor.XIAOMI, Vendor.OPPO), Vendors.order(Vendor.OTHER))
    }
}
