package com.rewards.feature.rewards

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rewards.core.domain.model.Reward
import com.rewards.core.domain.repository.RewardsRepository
import com.rewards.core.domain.usecase.RedeemRewardUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Presentation ViewModel in `:feature:rewards`.
 *
 * Notice it injects [RewardsRepository] and [RedeemRewardUseCase] from `:core:domain`.
 * It has zero knowledge of Retrofit, Room, or `RewardsRepositoryImpl` in `:data`.
 */
@HiltViewModel
class RewardsViewModel @Inject constructor(
    rewardsRepository: RewardsRepository,
    private val redeemRewardUseCase: RedeemRewardUseCase
) : ViewModel() {

    val rewards: StateFlow<List<Reward>> = rewardsRepository
        .observeAvailableRewards()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList()
        )

    fun onRedeemClicked(reward: Reward, currentPoints: Int) {
        viewModelScope.launch {
            redeemRewardUseCase(reward, currentPoints)
        }
    }
}
