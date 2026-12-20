package com.vocable.recorder.domain.experiment

/**
 * The two paywall treatments.
 *
 * [AnnualSavings] leads with the annual plan preselected and a "save 58%"
 * badge; [MonthlyTrial] leads with the monthly plan preselected and the free
 * trial as the headline. Same products, same prices, different framing.
 */
enum class PaywallVariant(val id: String) {
    AnnualSavings("annual_savings"),
    MonthlyTrial("monthly_trial"),
    ;

    companion object {
        fun fromId(id: String): PaywallVariant? = entries.firstOrNull { it.id == id }
    }
}

object PaywallExperiment {

    const val KEY: String = "paywall_framing_v1"

    /** Even split. Change the weights here, not at the call site. */
    val definition: Experiment<PaywallVariant> = Experiment(
        key = KEY,
        variants = listOf(
            ExperimentVariant(PaywallVariant.AnnualSavings, weight = 1),
            ExperimentVariant(PaywallVariant.MonthlyTrial, weight = 1),
        ),
    )

    /** Shown when the experiment flag is off. */
    val control: PaywallVariant = PaywallVariant.AnnualSavings
}
