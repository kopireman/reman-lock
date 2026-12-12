package com.reman.lock.battery

enum class BatteryComplianceState {
    NORMAL,
    MUST_CHARGE,
    MUST_UNPLUG
}

object BatteryStateEvaluator {
    const val DEFAULT_LOW_THRESHOLD = 40
    const val DEFAULT_HIGH_THRESHOLD = 90

    fun evaluate(
        levelPercent: Int,
        isPlugged: Boolean,
        lowThreshold: Int = DEFAULT_LOW_THRESHOLD,
        highThreshold: Int = DEFAULT_HIGH_THRESHOLD
    ): BatteryComplianceState {
        if (levelPercent < lowThreshold && !isPlugged) {
            return BatteryComplianceState.MUST_CHARGE
        }
        if (levelPercent >= highThreshold && isPlugged) {
            return BatteryComplianceState.MUST_UNPLUG
        }
        return BatteryComplianceState.NORMAL
    }
}
