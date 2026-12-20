package com.vocable.recorder.ui.paywall

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vocable.recorder.domain.experiment.PaywallVariant
import com.vocable.recorder.domain.model.SubscriptionPlan
import com.vocable.recorder.domain.model.SubscriptionProduct
import com.vocable.recorder.ui.components.CircleControlButton
import com.vocable.recorder.ui.components.InfoBanner
import com.vocable.recorder.ui.findActivity
import com.vocable.recorder.ui.theme.VocableTheme
import com.vocable.recorder.ui.theme.spacing
import com.vocable.recorder.ui.theme.vocableColors

@Composable
fun PaywallRoute(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: PaywallViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                PaywallEffect.Dismiss -> onDismiss()
                is PaywallEffect.Message -> {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(effect.text)
                }
            }
        }
    }

    PaywallScreen(
        state = state,
        snackbarHostState = snackbarHostState,
        onPlanSelected = viewModel::onPlanSelected,
        onPurchaseClick = { viewModel.onPurchaseClick(context.findActivity()) },
        onRestoreClick = viewModel::onRestoreClick,
        onCloseClick = onDismiss,
        modifier = modifier,
    )
}

/**
 * The paywall, in two framings.
 *
 * Both variants show the same two products at the same prices with the same
 * feature list. What changes is the default selection, the headline, the badge
 * and the call to action:
 *
 *  - `annual_savings` preselects the annual plan and leads with the discount.
 *  - `monthly_trial` preselects monthly and leads with the free trial.
 *
 * Keeping the difference to copy and default selection is what makes the result
 * readable: if the variants also differed in features or layout, a conversion
 * delta would not tell you which change caused it.
 */
@Composable
fun PaywallScreen(
    state: PaywallUiState,
    snackbarHostState: SnackbarHostState,
    onPlanSelected: (SubscriptionPlan) -> Unit,
    onPurchaseClick: () -> Unit,
    onRestoreClick: () -> Unit,
    onCloseClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val copyText = paywallCopy(
        variant = state.variant,
        trialDays = state.selectedProduct?.freeTrialDays,
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(
                    PaddingValues(
                        start = MaterialTheme.spacing.screen,
                        end = MaterialTheme.spacing.screen,
                        top = contentPadding.calculateTopPadding(),
                        bottom = contentPadding.calculateBottomPadding() + MaterialTheme.spacing.xl,
                    ),
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = MaterialTheme.spacing.sm),
                horizontalArrangement = Arrangement.End,
            ) {
                CircleControlButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close",
                    onClick = onCloseClick,
                    diameter = 40.dp,
                    container = MaterialTheme.colorScheme.surfaceContainerHigh,
                )
            }

            Spacer(modifier = Modifier.height(MaterialTheme.spacing.lg))

            // Hero mark: the waveform motif from the launcher icon, as a shape.
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(MaterialTheme.shapes.large)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.vocableColors.waveformStart,
                                MaterialTheme.vocableColors.waveformEnd,
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.size(28.dp),
                )
            }

            Spacer(modifier = Modifier.height(MaterialTheme.spacing.lg))

            Text(
                text = copyText.headline,
                style = MaterialTheme.typography.displaySmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(modifier = Modifier.height(MaterialTheme.spacing.sm))
            Text(
                text = copyText.subhead,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(modifier = Modifier.height(MaterialTheme.spacing.xl))

            PaywallFeature(
                icon = Icons.Rounded.Timer,
                title = "Unlimited recording length",
                body = "The free plan stops at three minutes. Pro does not stop.",
            )
            PaywallFeature(
                icon = Icons.Rounded.Folder,
                title = "Unlimited saved recordings",
                body = "Keep as many as you like instead of five.",
            )
            PaywallFeature(
                icon = Icons.Rounded.GraphicEq,
                title = "Transcribe any recording",
                body = "On-device speech to text, with no length cap.",
            )
            PaywallFeature(
                icon = Icons.Rounded.ContentCopy,
                title = "Export transcripts",
                body = "Copy and share the text anywhere.",
            )

            Spacer(modifier = Modifier.height(MaterialTheme.spacing.xl))

            when {
                state.billingUnavailableReason != null -> {
                    InfoBanner(
                        text = state.billingUnavailableReason,
                        icon = Icons.Rounded.Info,
                        container = MaterialTheme.colorScheme.errorContainer,
                        content = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }

                state.isLoadingProducts -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 140.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                else -> {
                    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.md)) {
                        state.annual?.let { annual ->
                            PlanCard(
                                title = "Annual",
                                priceLabel = annual.formattedPrice,
                                selected = state.selectedPlan == SubscriptionPlan.Annual,
                                onSelect = { onPlanSelected(SubscriptionPlan.Annual) },
                                supportingText = state.annualPerMonthLabel
                                    ?.let { "$it per month, billed yearly" },
                                badgeText = state.annualSavingsPercent
                                    ?.takeIf { state.variant == PaywallVariant.AnnualSavings }
                                    ?.let { "SAVE $it%" },
                                highlighted = state.variant == PaywallVariant.AnnualSavings,
                            )
                        }
                        state.monthly?.let { monthly ->
                            PlanCard(
                                title = "Monthly",
                                priceLabel = monthly.formattedPrice,
                                selected = state.selectedPlan == SubscriptionPlan.Monthly,
                                onSelect = { onPlanSelected(SubscriptionPlan.Monthly) },
                                supportingText = monthly.freeTrialDays
                                    ?.takeIf { it > 0 }
                                    ?.let { "Starts with $it days free" }
                                    ?: "Cancel any time",
                                badgeText = monthly.freeTrialDays
                                    ?.takeIf { it > 0 && state.variant == PaywallVariant.MonthlyTrial }
                                    ?.let { "$it DAYS FREE" },
                                highlighted = state.variant == PaywallVariant.MonthlyTrial,
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(MaterialTheme.spacing.xl))

            Button(
                onClick = onPurchaseClick,
                enabled = state.canPurchase,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                if (state.purchaseInFlight) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text(
                        text = if (state.isPro) "You're on Pro" else copyText.cta,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }

            Spacer(modifier = Modifier.height(MaterialTheme.spacing.md))

            Text(
                text = copyText.disclaimer,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                TextButton(onClick = onRestoreClick) {
                    Text("Restore purchases")
                }
            }
        }
    }
}

@Composable
private fun PaywallFeature(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = MaterialTheme.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.lg),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(MaterialTheme.shapes.small)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Variant-dependent copy. The only place the two treatments actually differ. */
private data class PaywallCopy(
    val headline: String,
    val subhead: String,
    val cta: String,
    val disclaimer: String,
)

private fun paywallCopy(variant: PaywallVariant?, trialDays: Int?): PaywallCopy = when (variant) {
    PaywallVariant.MonthlyTrial -> PaywallCopy(
        headline = if (trialDays != null && trialDays > 0) {
            "Try Pro free for $trialDays days"
        } else {
            "Go Pro, month to month"
        },
        subhead = "Unlimited recordings and transcription. Cancel whenever you like.",
        cta = if (trialDays != null && trialDays > 0) "Start free trial" else "Subscribe monthly",
        disclaimer = "Renews monthly until cancelled. Manage or cancel in Google Play.",
    )

    // AnnualSavings is also the control arm, so it is the default here.
    else -> PaywallCopy(
        headline = "Record without limits",
        subhead = "One subscription unlocks unlimited length, unlimited recordings and transcript export.",
        cta = "Continue",
        disclaimer = "Renews automatically until cancelled. Manage or cancel in Google Play.",
    )
}

@Preview(showBackground = true, heightDp = 1100)
@Composable
private fun PaywallAnnualPreview() {
    VocableTheme {
        PaywallScreen(
            state = PaywallUiState(
                variant = PaywallVariant.AnnualSavings,
                selectedPlan = SubscriptionPlan.Annual,
                monthly = previewMonthly,
                annual = previewAnnual,
                isLoadingProducts = false,
                annualSavingsPercent = 58,
                annualPerMonthLabel = "$2.08",
            ),
            snackbarHostState = SnackbarHostState(),
            onPlanSelected = {},
            onPurchaseClick = {},
            onRestoreClick = {},
            onCloseClick = {},
        )
    }
}

@Preview(showBackground = true, heightDp = 1100)
@Composable
private fun PaywallTrialPreview() {
    VocableTheme {
        PaywallScreen(
            state = PaywallUiState(
                variant = PaywallVariant.MonthlyTrial,
                selectedPlan = SubscriptionPlan.Monthly,
                monthly = previewMonthly,
                annual = previewAnnual,
                isLoadingProducts = false,
                annualSavingsPercent = 58,
                annualPerMonthLabel = "$2.08",
            ),
            snackbarHostState = SnackbarHostState(),
            onPlanSelected = {},
            onPurchaseClick = {},
            onRestoreClick = {},
            onCloseClick = {},
        )
    }
}

private val previewMonthly = SubscriptionProduct(
    productId = "vocable_pro",
    plan = SubscriptionPlan.Monthly,
    offerToken = "token-monthly",
    formattedPrice = "$4.99",
    priceAmountMicros = 4_990_000L,
    priceCurrencyCode = "USD",
    billingPeriodIso = "P1M",
    freeTrialDays = 7,
)

private val previewAnnual = SubscriptionProduct(
    productId = "vocable_pro",
    plan = SubscriptionPlan.Annual,
    offerToken = "token-annual",
    formattedPrice = "$24.99",
    priceAmountMicros = 24_990_000L,
    priceCurrencyCode = "USD",
    billingPeriodIso = "P1Y",
    freeTrialDays = null,
)
