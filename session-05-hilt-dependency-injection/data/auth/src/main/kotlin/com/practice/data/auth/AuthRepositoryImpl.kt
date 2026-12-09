package com.practice.data.auth

import com.practice.core.domain.model.AuthSession
import com.practice.core.domain.repository.AuthRepository
import com.practice.core.network.SessionTokenStore
import com.practice.core.network.api.AuthApi
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared session state holder. Keeping mutable state in a dedicated @Singleton store
 * allows AuthRepositoryImpl itself to remain unscoped and stateless.
 */
@Singleton
class SessionStateStore @Inject constructor() {
    private val _session = MutableStateFlow(AuthSession(userId = "", isSignedIn = false))
    val session: Flow<AuthSession> = _session.asStateFlow()

    fun update(session: AuthSession) {
        _session.value = session
    }
}

/**
 * Unscoped stateless repository coordinating AuthApi and shared SessionStateStore/SessionTokenStore.
 */
class AuthRepositoryImpl @Inject constructor(
    private val authApi: AuthApi,
    private val tokenStore: SessionTokenStore,
    private val sessionStateStore: SessionStateStore
) : AuthRepository {

    override fun observeSession(): Flow<AuthSession> = sessionStateStore.session

    override suspend fun signInWithToken(token: String): Result<AuthSession> =
        try {
            val response = authApi.exchangeToken(token)
            tokenStore.updateToken(response.accessToken)
            val session = AuthSession(userId = response.userId, isSignedIn = true)
            sessionStateStore.update(session)
            Result.success(session)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(e)
        }

    override suspend fun signOut() {
        tokenStore.updateToken(null)
        sessionStateStore.update(AuthSession(userId = "", isSignedIn = false))
    }
}
