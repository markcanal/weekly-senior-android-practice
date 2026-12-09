package com.rewards.app

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import com.rewards.feature.rewards.RewardsRoute
import com.rewards.feature.rewards.rewardsScreen

/**
 * Composition root navigation wiring in `:app`.
 *
 * Cross-feature communication is coordinated here:
 * `:feature:rewards` invokes `onNavigateToProfile()`, and `:app` translates that callback
 * into navigating to `:feature:profile`'s route—keeping feature modules completely decoupled.
 */
@Composable
fun RewardsAppNavHost(navController: NavHostController) {
    NavHost(
        navController = navController,
        startDestination = RewardsRoute
    ) {
        rewardsScreen(
            onNavigateToProfile = {
                // navController.navigate(ProfileRoute)
            },
            onNavigateToCheckout = { rewardId ->
                // navController.navigate(CheckoutRoute(rewardId))
            }
        )
    }
}
