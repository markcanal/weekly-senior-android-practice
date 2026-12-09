package com.rewards.core.domain.repository

import com.rewards.core.domain.model.Reward
import kotlinx.coroutines.flow.Flow

/**
 * Repository contract owned by `:core:domain`.
 *
 * Inverting dependency direction: `:core:data` depends on `:core:domain` to implement
 * this interface, rather than `:core:domain` or `:feature:rewards` depending on `:core:data`.
 */
interface RewardsRepository {
    fun observeAvailableRewards(): Flow<List<Reward>>
    suspend fun redeemReward(rewardId: String): Result<Unit>
}
