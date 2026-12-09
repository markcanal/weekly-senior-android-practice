package com.practice.core.domain.repository

import com.practice.core.domain.model.AuthSession
import kotlinx.coroutines.flow.Flow

interface AuthRepository {
    fun observeSession(): Flow<AuthSession>
    suspend fun signInWithToken(token: String): Result<AuthSession>
    suspend fun signOut()
}
