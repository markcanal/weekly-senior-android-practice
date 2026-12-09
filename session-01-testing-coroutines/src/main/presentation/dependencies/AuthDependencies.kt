package presentation.dependencies

object NoParams

data class User(
    val id: String,
    val email: String
)

interface GetCurrentUserUseCase {
    suspend operator fun invoke(params: NoParams): User?
}

interface PushTokenProvider {
    suspend fun getToken(): String?
}

interface RegisterTokenUseCase {
    suspend operator fun invoke(token: String)
}
