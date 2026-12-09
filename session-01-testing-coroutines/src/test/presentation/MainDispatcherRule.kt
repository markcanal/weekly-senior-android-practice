package presentation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/**
 * A JUnit TestRule that swaps the Main dispatcher with a [TestDispatcher].
 *
 * Essential for testing ViewModels because [viewModelScope] internally defaults to [Dispatchers.Main.immediate].
 * Without this rule, tests throwing "Method getMainLooper in android.os.Looper not mocked" or race conditions will occur.
 *
 * Defaults to [StandardTestDispatcher], giving full deterministic control over coroutine execution via virtual time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(
    val testDispatcher: TestDispatcher = StandardTestDispatcher()
) : TestWatcher() {

    override fun starting(description: Description) {
        Dispatchers.setMain(testDispatcher)
    }

    override fun finished(description: Description) {
        Dispatchers.resetMain()
    }
}
