package com.practice.data.inventory

import com.practice.core.domain.inventory.Clock
import com.practice.core.domain.inventory.ConnectivityMonitor
import com.practice.core.domain.inventory.SyncTrigger
import com.practice.core.domain.inventory.SynchronizationGateway
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Complete in-process synchronization scheduler (P1-006, P1-011).
 *
 * Handles:
 * 1. Startup while already online (`STARTUP_ONLINE`).
 * 2. Newly persisted local mutations while online (`notifyLocalMutation()`).
 * 3. Connectivity restoration `false -> true` (`CONNECTIVITY_RESTORED`).
 * 4. Retry backoff expiration using [clock] + coroutine `delay` (deterministic under `runTest`).
 * 5. Manual retry (`triggerManualSync()`).
 * 6. Trigger coalescing while a sync pass is already running (zero lost triggers).
 *
 * Explicitly scoped to single-process execution. Persistent OS-managed background
 * scheduling (`WorkManager`) is deferred and not claimed to be implemented here.
 */
class ConnectivityTriggeredSyncScheduler(
    private val connectivityMonitor: ConnectivityMonitor,
    private val syncGateway: SynchronizationGateway,
    private val clock: Clock,
    private val scope: CoroutineScope
) {
    private val lock = Any()
    private var runnerJob: Job? = null
    private var connectivityJob: Job? = null
    private var retryJob: Job? = null
    private var isSyncing: Boolean = false
    private var pendingTrigger: SyncTrigger? = null
    private var started: Boolean = false

    fun start() {
        synchronized(lock) {
            if (started) return
            started = true
        }

        // Trigger on startup if already online.
        if (connectivityMonitor.isCurrentlyConnected()) {
            enqueueTrigger(SyncTrigger.STARTUP_ONLINE)
        }

        var previouslyConnected = connectivityMonitor.isCurrentlyConnected()
        connectivityJob = scope.launch {
            connectivityMonitor.isConnected
                .distinctUntilChanged()
                .collect { connected ->
                    val restored = !previouslyConnected && connected
                    previouslyConnected = connected
                    if (restored) {
                        enqueueTrigger(SyncTrigger.CONNECTIVITY_RESTORED)
                    } else if (!connected) {
                        cancelRetryTimer()
                    }
                }
        }
    }

    fun stop() {
        synchronized(lock) {
            started = false
            pendingTrigger = null
        }
        connectivityJob?.cancel()
        connectivityJob = null
        cancelRetryTimer()
        runnerJob?.cancel()
        runnerJob = null
    }

    fun notifyLocalMutation() {
        if (connectivityMonitor.isCurrentlyConnected()) {
            enqueueTrigger(SyncTrigger.LOCAL_MUTATION)
        }
    }

    fun triggerManualSync() {
        enqueueTrigger(SyncTrigger.MANUAL)
    }

    /**
     * Suspends until any currently running or queued sync pass finishes.
     * Useful for deterministic verification when the underlying gateway performs
     * asynchronous database work (e.g., Room `withTransaction`).
     */
    suspend fun awaitIdle() {
        while (true) {
            val activeJob = synchronized(lock) {
                if (!isSyncing && pendingTrigger == null) null else runnerJob
            } ?: return
            activeJob.join()
        }
    }

    private fun enqueueTrigger(trigger: SyncTrigger) {
        val shouldLaunch = synchronized(lock) {
            if (!started && trigger != SyncTrigger.MANUAL) return
            if (isSyncing) {
                // Coalesce while preserving the highest-priority pending trigger.
                pendingTrigger = pendingTrigger ?: trigger
                false
            } else {
                isSyncing = true
                true
            }
        }

        if (shouldLaunch) {
            cancelRetryTimer()
            runnerJob = scope.launch {
                drainTriggers(trigger)
            }
        }
    }

    private suspend fun drainTriggers(initialTrigger: SyncTrigger) {
        var nextTrigger: SyncTrigger? = initialTrigger
        while (nextTrigger != null) {
            val summary = try {
                syncGateway.synchronize(nextTrigger)
            } catch (ce: CancellationException) {
                synchronized(lock) {
                    isSyncing = false
                    pendingTrigger = null
                }
                throw ce
            }

            val followUp = synchronized(lock) {
                val queued = pendingTrigger
                pendingTrigger = null
                if (queued == null) {
                    isSyncing = false
                }
                queued
            }

            if (followUp == null) {
                scheduleRetryIfNeeded(summary.earliestNextRetryAtEpochMs)
            }
            nextTrigger = followUp
        }
    }

    private fun scheduleRetryIfNeeded(earliestRetryAtEpochMs: Long?) {
        if (earliestRetryAtEpochMs == null) return
        if (!connectivityMonitor.isCurrentlyConnected()) return

        val delayMs = (earliestRetryAtEpochMs - clock.nowEpochMs()).coerceAtLeast(0L)
        cancelRetryTimer()
        retryJob = scope.launch {
            delay(delayMs)
            if (connectivityMonitor.isCurrentlyConnected()) {
                enqueueTrigger(SyncTrigger.RETRY_BACKOFF_ELAPSED)
            }
        }
    }

    private fun cancelRetryTimer() {
        retryJob?.cancel()
        retryJob = null
    }
}
