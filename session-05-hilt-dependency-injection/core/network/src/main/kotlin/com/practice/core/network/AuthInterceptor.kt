package com.practice.core.network

import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Shared in-memory/persisted token holder.
 * Scoped to @Singleton because session token state must be shared process-wide
 * across authenticated network calls.
 */
@Singleton
class SessionTokenStore @Inject constructor() {
    @Volatile
    private var currentToken: String? = null

    fun getToken(): String? = currentToken

    fun updateToken(token: String?) {
        currentToken = token
    }
}

class AuthInterceptor @Inject constructor(
    private val tokenStore: SessionTokenStore
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val token = tokenStore.getToken()
        val request = if (token != null) {
            original.newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        } else {
            original
        }
        return chain.proceed(request)
    }
}
