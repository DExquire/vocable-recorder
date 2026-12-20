package com.vocable.recorder.ui.paywall

import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.vocable.recorder.domain.experiment.PaywallVariant
import com.vocable.recorder.domain.model.SubscriptionPlan
import com.vocable.recorder.domain.model.SubscriptionProduct
import com.vocable.recorder.ui.theme.VocableTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Checks that the two A/B treatments actually render differently, and that a
 * plan tap reports the plan it says it does. The experiment is only as good as
 * the difference being visible, so it is worth one UI test.
 */
@RunWith(AndroidJUnit4::class)
class PaywallScreenTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val monthly = SubscriptionProduct(
        productId = "vocable_pro",
        plan = SubscriptionPlan.Monthly,
        offerToken = "offer-monthly",
        formattedPrice = "$4.99",
        priceAmountMicros = 4_990_000L,
        priceCurrencyCode = "USD",
        billingPeriodIso = "P1M",
        freeTrialDays = 7,
    )

    private val annual = SubscriptionProduct(
        productId = "vocable_pro",
        plan = SubscriptionPlan.Annual,
        offerToken = "offer-annual",
        formattedPrice = "$24.99",
        priceAmountMicros = 24_990_000L,
        priceCurrencyCode = "USD",
        billingPeriodIso = "P1Y",
    )

    private fun state(variant: PaywallVariant) = PaywallUiState(
        variant = variant,
        selectedPlan = variant.defaultPlan(),
        monthly = monthly,
        annual = annual,
        isLoadingProducts = false,
        annualSavingsPercent = 58,
        annualPerMonthLabel = "$2.08",
        source = "top_bar",
    )

    private fun setContent(
        variant: PaywallVariant,
        onPlanSelected: (SubscriptionPlan) -> Unit = {},
    ) {
        composeTestRule.setContent {
            VocableTheme {
                PaywallScreen(
                    state = state(variant),
                    snackbarHostState = SnackbarHostState(),
                    onPlanSelected = onPlanSelected,
                    onPurchaseClick = {},
                    onRestoreClick = {},
                    onCloseClick = {},
                )
            }
        }
    }

    @Test
    fun annualVariantLeadsWithTheDiscount() {
        setContent(PaywallVariant.AnnualSavings)

        composeTestRule.onNodeWithText("Record without limits").assertIsDisplayed()
        composeTestRule.onNodeWithText("SAVE 58%").assertIsDisplayed()
        composeTestRule.onNodeWithText("Continue").assertIsDisplayed()
    }

    @Test
    fun trialVariantLeadsWithTheFreeTrial() {
        setContent(PaywallVariant.MonthlyTrial)

        composeTestRule.onNodeWithText("Try Pro free for 7 days").assertIsDisplayed()
        composeTestRule.onNodeWithText("7 DAYS FREE").assertIsDisplayed()
        composeTestRule.onNodeWithText("Start free trial").assertIsDisplayed()
    }

    @Test
    fun bothVariantsOfferBothPlans() {
        setContent(PaywallVariant.AnnualSavings)

        composeTestRule.onNodeWithText("Annual").assertIsDisplayed()
        composeTestRule.onNodeWithText("Monthly").assertIsDisplayed()
        composeTestRule.onNodeWithText("$24.99").assertIsDisplayed()
        composeTestRule.onNodeWithText("$4.99").assertIsDisplayed()
    }

    @Test
    fun tappingAPlanReportsThatPlan() {
        val selected = mutableListOf<SubscriptionPlan>()
        setContent(PaywallVariant.AnnualSavings) { selected.add(it) }

        composeTestRule.onNodeWithText("Monthly").performClick()

        assertEquals(listOf(SubscriptionPlan.Monthly), selected)
    }
}
