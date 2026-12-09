package com.practice.core.domain.model

data class Product(
    val id: String,
    val name: String,
    val priceUsd: Double
)

data class AuthSession(
    val userId: String,
    val isSignedIn: Boolean
)

sealed interface ExternalAuthResult {
    data class Success(val authCode: String) : ExternalAuthResult
    data object Cancelled : ExternalAuthResult
    data class Failure(val reason: String) : ExternalAuthResult
}
