package com.orbit.app.core.tools.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DateTimeArgParserTest {

    @Test
    fun parseIsoToEpochMillis_handlesRelativeMinutes() {
        val now = System.currentTimeMillis()
        val parsed = DateTimeArgParser.parseIsoToEpochMillis("in 5 minutes")
        assertNotNull(parsed)
        val diff = parsed!! - now
        assertTrue("Expected approx 5 min (300,000ms), got $diff", diff in 290_000L..310_000L)
    }

    @Test
    fun parseIsoToEpochMillis_handlesRelativeHours() {
        val now = System.currentTimeMillis()
        val parsed = DateTimeArgParser.parseIsoToEpochMillis("in 2 hours")
        assertNotNull(parsed)
        val diff = parsed!! - now
        assertTrue("Expected approx 2 hr (7,200,000ms), got $diff", diff in 7_190_000L..7_210_000L)
    }

    @Test
    fun parseIsoToEpochMillis_handlesNumericEpoch() {
        val future = System.currentTimeMillis() + 600000L
        val parsed = DateTimeArgParser.parseIsoToEpochMillis(future.toString())
        assertEquals(future, parsed)
    }
}
