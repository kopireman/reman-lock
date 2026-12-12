package com.reman.lock.battery

import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryStateEvaluatorTest {

    @Test
    fun belowFortyUnpluggedMustCharge() {
        assertEquals(
            BatteryComplianceState.MUST_CHARGE,
            BatteryStateEvaluator.evaluate(levelPercent = 39, isPlugged = false)
        )
        assertEquals(
            BatteryComplianceState.NORMAL,
            BatteryStateEvaluator.evaluate(levelPercent = 39, isPlugged = true)
        )
        assertEquals(
            BatteryComplianceState.NORMAL,
            BatteryStateEvaluator.evaluate(levelPercent = 40, isPlugged = false)
        )
    }

    @Test
    fun ninetyOrAbovePluggedMustUnplug() {
        assertEquals(
            BatteryComplianceState.MUST_UNPLUG,
            BatteryStateEvaluator.evaluate(levelPercent = 90, isPlugged = true)
        )
        assertEquals(
            BatteryComplianceState.MUST_UNPLUG,
            BatteryStateEvaluator.evaluate(levelPercent = 100, isPlugged = true)
        )
        assertEquals(
            BatteryComplianceState.NORMAL,
            BatteryStateEvaluator.evaluate(levelPercent = 90, isPlugged = false)
        )
    }

    @Test
    fun middleRangeIsNormal() {
        assertEquals(
            BatteryComplianceState.NORMAL,
            BatteryStateEvaluator.evaluate(levelPercent = 65, isPlugged = false)
        )
        assertEquals(
            BatteryComplianceState.NORMAL,
            BatteryStateEvaluator.evaluate(levelPercent = 65, isPlugged = true)
        )
    }
}
