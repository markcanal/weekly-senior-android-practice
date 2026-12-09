package presentation.fakes

import kotlinx.coroutines.CompletableDeferred
import presentation.dependencies.GetCurrentUserUseCase
import presentation.dependencies.NoParams
import presentation.dependencies.PushTokenProvider
import presentation.dependencies.RegisterTokenUseCase
import presentation.dependencies.User

/**
 * Predictable, thread-safe fake for [GetCurrentUserUseCase].
 */
class FakeGetCurrentUserUseCase : GetCurrentUserUseCase {
    var userToReturn: User? = null
    var callCount: Int = 0
        private set

    override suspend fun invoke(params: NoParams): User? {
        callCount++
        return userToReturn
    }
}

/**
 * Predictable fake for [PushTokenProvider].
 */
class FakePushTokenProvider : PushTokenProvider {
    var tokenToReturn: String? = null
    var callCount: Int = 0
        private set

    override suspend fun getToken(): String? {
        callCount++
        return tokenToReturn
    }
}

/**
 * Controlled fake for [RegisterTokenUseCase].
 *
 * Supports deliberate coroutine suspension via [suspensionGate], enabling
 * Scenario D where we verify state publication without waiting for background work.
 */
class FakeRegisterTokenUseCase : RegisterTokenUseCase {
    val registeredTokens = mutableListOf<String>()
    var suspensionGate: CompletableDeferred<Unit>? = null
    var callCount: Int = 0
        private set

    override suspend fun invoke(token: String) {
        callCount++
        // If a suspension gate is provided, wait until the test explicitly unlocks it
        suspensionGate?.await()
        registeredTokens.add(token)
    }
}
