package com.vocable.recorder.core

import kotlin.math.roundToInt

/** Price arithmetic for the paywall's savings badge. */
object PriceMath {

    /**
     * Percent saved by paying annually instead of twelve months.
     * Returns null when either price is missing or the annual plan is not
     * actually cheaper - a badge that says "save 0%" is worse than no badge.
     */
    fun annualSavingsPercent(monthlyMicros: Long, annualMicros: Long): Int? {
        if (monthlyMicros <= 0L || annualMicros <= 0L) return null
        val twelveMonths = monthlyMicros * 12
        if (annualMicros >= twelveMonths) return null
        val saved = (twelveMonths - annualMicros).toDouble() / twelveMonths.toDouble()
        val percent = (saved * 100).roundToInt()
        return percent.takeIf { it > 0 }
    }

    /** Annual price expressed as a per-month figure, in micros. */
    fun annualAsMonthlyMicros(annualMicros: Long): Long = annualMicros / 12
}
