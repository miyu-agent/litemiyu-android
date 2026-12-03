package io.github.miyu_agent.litemiyu.engine

import org.junit.Assert.assertEquals
import org.junit.Test

/** 思考程度几档的先后照 miyu-web `effort_order`（[EffortOrder]）。 */
class EffortOrderTest {
    @Test
    fun knownLevelsFollowTheWebOrder() {
        val core = listOf("default", "high", "low", "max", "minimal")
        assertEquals(listOf("default", "minimal", "low", "high", "max"), EffortOrder.sort(core) { it })
    }

    @Test
    fun offAndOnSurroundTheDefault() {
        assertEquals(listOf("off", "default", "on"), EffortOrder.sort(listOf("default", "on", "off")) { it })
    }

    @Test
    fun unknownNamesKeepTheirOrderAtTheEnd() {
        val core = listOf("default", "深度🤔", "high", "turbo")
        assertEquals(listOf("default", "high", "深度🤔", "turbo"), EffortOrder.sort(core) { it })
    }
}
