package com.practice.core.domain.repository

import com.practice.core.domain.model.Product

interface ProductRepository {
    suspend fun fetchProducts(): Result<List<Product>>
}
