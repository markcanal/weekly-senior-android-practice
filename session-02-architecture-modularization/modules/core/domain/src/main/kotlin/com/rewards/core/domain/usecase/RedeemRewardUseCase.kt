package com.rewards.core.domain.usecase

import com.rewards.core.domain.model.Reward
import com.rewards.core.domain.repository.RewardsRepository
import javax.inject.Inject

/**
 * Pure business logic owned by `:core:domain` (or feature-scoped domain if exclusive).
 * Note: Uses standard `javax.inject.Inject` so `:core:domain` stays independent of Android/Hilt SDK.
 */
class RedeemRewardUseCase @Inject constructor(
    private val rewardsRepository: RewardsRepository
) {
    suspend operator fun invoke(reward: Reward, currentUserPoints: Int): Result<Unit> {
        if (currentUserPoints < reward.pointsCost) {
            return Result.failure(IllegalStateException("Insufficient reward points"))
        }
        return rewardsRepository.redeemReward(reward.id)
    }
}
