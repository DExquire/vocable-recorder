package com.vocable.recorder.core

import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

/**
 * Formats a price in micros using the currency Play reported.
 *
 * Play already hands back a localised `formattedPrice` for every phase, and that
 * is what the UI shows for the real prices. This exists only for the derived
 * "x / month" figure on the annual plan, which Play does not provide.
 */
object MicrosFormat {

    fun format(micros: Long, currencyCode: String, locale: Locale = Locale.getDefault()): String {
        val amount = micros / 1_000_000.0
        return runCatching {
            NumberFormat.getCurrencyInstance(locale).apply {
                currency = Currency.getInstance(currencyCode)
                maximumFractionDigits = 2
                minimumFractionDigits = if (amount % 1.0 == 0.0) 0 else 2
            }.format(amount)
        }.getOrElse {
            // Unknown currency code: fall back to a plain number plus the code.
            String.format(locale, "%.2f %s", amount, currencyCode)
        }
    }
}
