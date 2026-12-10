package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 删了一家以后，默认模型指着的是不是它（[StaleDefaults]）。 */
class StaleDefaultsTest {
    @Test
    fun theProviderIsWhatComesBeforeTheFirstSlash() {
        assertTrue(StaleDefaults.ofProvider("magpie/opencode-go/deepseek-v4.1-flash", "magpie"))
        assertFalse("模型名里的 / 不算", StaleDefaults.ofProvider("magpie/opencode-go/deepseek-v4.1-flash", "opencode-go"))
        assertFalse("编号是前缀不算", StaleDefaults.ofProvider("magpie-2/m1", "magpie"))
        assertTrue(StaleDefaults.ofProvider("custom/看图🐱", "custom"))
    }

    @Test
    fun aTierOrAReferenceWithoutAProviderIsNeverStale() {
        assertFalse(StaleDefaults.ofProvider("@flagship", "flagship"))
        assertFalse(StaleDefaults.ofProvider("m1", "m1"))
    }
}
