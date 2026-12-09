package com.practice.data.auth.di

import com.practice.core.domain.repository.AuthRepository
import com.practice.data.auth.AuthRepositoryImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class AuthDataModule {

    /**
     * Unscoped @Binds mapping: zero runtime factory overhead, and consumers
     * do not pin a stateless coordinator in SingletonComponent.
     */
    @Binds
    abstract fun bindAuthRepository(
        implementation: AuthRepositoryImpl
    ): AuthRepository
}
