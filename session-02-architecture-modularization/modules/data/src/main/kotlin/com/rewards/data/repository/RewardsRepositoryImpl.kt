package com.rewards.data.repository

import com.rewards.core.domain.model.Reward
import com.rewards.core.domain.repository.RewardsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Concrete repository implementation living inside `:data`.
 * Marked `internal` so no module (even `:app` if outside package/module) directly instantiates it;
 * only Hilt binds it to the public [RewardsRepository] interface.
 */
@Singleton
internal class RewardsRepositoryImpl @Inject constructor(
    // private val api: RewardsRetrofitApi,
    // private val dao: RewardsDao
) : RewardsRepository {

    override fun observeAvailableRewards(): Flow<List<Reward>> {
        return flowOf(
            listOf(
                Reward(id = "r1", title = "Free Coffee", pointsCost = 150),
                Reward(id = "r2", title = "$10 Voucher", pointsCost = 500)
            )
        )
    }

    override suspend fun redeemReward(rewardId: String): Result<Unit> {
        return Result.success(Unit)
    }
}
