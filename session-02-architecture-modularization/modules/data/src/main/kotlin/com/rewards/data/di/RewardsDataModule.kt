package com.rewards.data.di

import com.rewards.core.domain.repository.RewardsRepository
import com.rewards.data.repository.RewardsRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt binding module living alongside the implementation in `:data`.
 *
 * Why here?
 * - `:core:domain` does not depend on `:data` or Hilt Android.
 * - `:feature:rewards` does not depend on `:data`.
 * - `:app` links both `:feature:rewards` and `:data`, allowing Hilt's Dagger annotation processor
 *   in `:app` to discover this `@InstallIn(SingletonComponent::class)` module and supply
 *   [RewardsRepositoryImpl] whenever `:feature:rewards` requests [RewardsRepository].
 */
@Module
@InstallIn(SingletonComponent::class)
internal abstract class RewardsDataModule {

    @Binds
    @Singleton
    abstract fun bindRewardsRepository(
        impl: RewardsRepositoryImpl
    ): RewardsRepository
}
