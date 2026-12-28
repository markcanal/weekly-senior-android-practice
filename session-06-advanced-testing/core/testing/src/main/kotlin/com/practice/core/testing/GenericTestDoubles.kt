package com.practice.core.testing

import com.practice.core.domain.inventory.Clock
import com.practice.core.domain.inventory.ConnectivityMonitor
import com.practice.core.domain.inventory.OperationIdGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/**
 * Generic deterministic clock for pure JVM and Android tests.
 */
class FakeClock(
    private var currentEpochMs: Long = 1_700_000_000_000L
) : Clock {
    override fun nowEpochMs(): Long = currentEpochMs

    fun advanceBy(millis: Long) {
        require(millis >= 0) { "Clock cannot move backwards in advanceBy: $millis" }
        currentEpochMs += millis
    }

    fun setTo(epochMs: Long) {
        currentEpochMs = epochMs
    }
}

/**
 * Generic deterministic ID generator producing predictable sequential identifiers.
 */
class FakeOperationIdGenerator(
    private val prefix: String = "op"
) : OperationIdGenerator {
    private var counter = 0

    override fun nextId(): String = "$prefix-${++counter}"

    fun reset() {
        counter = 0
    }
}

/**
 * Generic controllable connectivity monitor for deterministic sync scheduling tests.
 */
class FakeConnectivityMonitor(
    initialConnected: Boolean = false
) : ConnectivityMonitor {
    private val connectedState = MutableStateFlow(initialConnected)

    override val isConnected: Flow<Boolean> = connectedState.asStateFlow()

    override fun isCurrentlyConnected(): Boolean = connectedState.value

    fun setConnected(connected: Boolean) {
        connectedState.value = connected
    }
}

/**
 * Reusable JUnit rule swapping [Dispatchers.Main] with a [StandardTestDispatcher]
 * so ViewModel tests share a single deterministic [kotlinx.coroutines.test.TestCoroutineScheduler].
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
