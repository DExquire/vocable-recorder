package com.vocable.recorder.core

/**
 * Minimal ISO-8601 period parser for the subset Play actually returns for
 * billing periods and trial lengths: `P1W`, `P7D`, `P1M`, `P6M`, `P1Y`.
 *
 * Hand-rolled rather than `java.time.Period` so it is testable on a plain JVM
 * without desugaring concerns, and so a malformed value from the Play response
 * degrades to null instead of throwing in the middle of building the paywall.
 */
object IsoPeriod {

    private val PATTERN = Regex(
        """^P(?:(\d+)Y)?(?:(\d+)M)?(?:(\d+)W)?(?:(\d+)D)?$""",
        RegexOption.IGNORE_CASE,
    )

    data class Parsed(val years: Int, val months: Int, val weeks: Int, val days: Int) {
        val isEmpty: Boolean get() = years == 0 && months == 0 && weeks == 0 && days == 0
    }

    fun parse(iso: String?): Parsed? {
        if (iso.isNullOrBlank()) return null
        val match = PATTERN.matchEntire(iso.trim()) ?: return null
        val (y, m, w, d) = match.destructured
        val parsed = Parsed(
            years = y.toIntOrNull() ?: 0,
            months = m.toIntOrNull() ?: 0,
            weeks = w.toIntOrNull() ?: 0,
            days = d.toIntOrNull() ?: 0,
        )
        return parsed.takeUnless { it.isEmpty }
    }

    /** Approximate length in days. Used only for "7-day free trial" copy. */
    fun toApproximateDays(iso: String?): Int? {
        val parsed = parse(iso) ?: return null
        return parsed.years * 365 + parsed.months * 30 + parsed.weeks * 7 + parsed.days
    }

    /** "month", "year", "week", "day" - the unit shown next to a price. */
    fun unitLabel(iso: String?): String? {
        val parsed = parse(iso) ?: return null
        return when {
            parsed.years > 0 -> "year"
            parsed.months > 0 -> "month"
            parsed.weeks > 0 -> "week"
            else -> "day"
        }
    }
}
