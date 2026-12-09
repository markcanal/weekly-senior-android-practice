package com.practice.core.network.api

import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

data class AuthTokenDto(
    val userId: String,
    val accessToken: String
)

data class ProductDto(
    val id: String,
    val name: String,
    val priceUsd: Double
)

interface AuthApi {
    @POST("auth/exchange")
    suspend fun exchangeToken(@Query("code") token: String): AuthTokenDto
}

interface ProductApi {
    @GET("products")
    suspend fun getProducts(): List<ProductDto>
}
