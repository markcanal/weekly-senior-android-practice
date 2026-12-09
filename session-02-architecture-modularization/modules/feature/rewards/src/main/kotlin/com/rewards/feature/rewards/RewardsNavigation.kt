package com.rewards.feature.rewards

import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import kotlinx.serialization.Serializable

/**
 * Type-safe route contract exposed by `:feature:rewards`.
 * `:app` wires this screen into the NavHost and provides navigation lambdas
 * so `:feature:rewards` never imports `:feature:auth` or `:feature:checkout`.
 */
@Serializable
data object RewardsRoute

fun NavGraphBuilder.rewardsScreen(
    onNavigateToProfile: () -> Unit,
    onNavigateToCheckout: (rewardId: String) -> Unit
) {
    composable<RewardsRoute> {
        // RewardsRouteScreen(
        //     onNavigateToProfile = onNavigateToProfile,
        //     onNavigateToCheckout = onNavigateToCheckout
        // )
    }
}
