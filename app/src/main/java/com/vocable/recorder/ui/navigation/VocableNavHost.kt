package com.vocable.recorder.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.vocable.recorder.ui.home.HomeRoute
import com.vocable.recorder.ui.paywall.PaywallRoute
import com.vocable.recorder.ui.paywall.PaywallViewModel

/**
 * Two destinations. The paywall carries its entry point as a route argument so
 * `paywall_shown` can be attributed to what triggered it - top bar, library
 * limit, duration limit, transcription limit - which is the difference between
 * an experiment result you can act on and a number.
 */
object VocableDestinations {
    const val HOME = "home"
    const val PAYWALL = "paywall?${PaywallViewModel.ARG_SOURCE}={${PaywallViewModel.ARG_SOURCE}}"

    fun paywall(source: String): String = "paywall?${PaywallViewModel.ARG_SOURCE}=$source"
}

@Composable
fun VocableNavHost(
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
) {
    NavHost(
        navController = navController,
        startDestination = VocableDestinations.HOME,
        modifier = modifier,
    ) {
        composable(route = VocableDestinations.HOME) {
            HomeRoute(
                onNavigateToPaywall = { source ->
                    navController.navigate(VocableDestinations.paywall(source)) {
                        // Hitting two limits in a row must not stack two paywalls.
                        launchSingleTop = true
                    }
                },
            )
        }

        composable(
            route = VocableDestinations.PAYWALL,
            arguments = listOf(
                navArgument(PaywallViewModel.ARG_SOURCE) {
                    type = NavType.StringType
                    defaultValue = ""
                },
            ),
        ) {
            PaywallRoute(
                onDismiss = {
                    if (!navController.popBackStack()) {
                        navController.navigate(VocableDestinations.HOME) {
                            popUpTo(VocableDestinations.HOME) { inclusive = true }
                        }
                    }
                },
            )
        }
    }
}
