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
 * Complete in-process synchronization scheduler (P1-006, P1-011, P1-014, P1-019, P2-009).
 *
 * Handles:
 * 1. Startup while already online (`STARTUP_ONLINE`).
 * 2. Newly persisted local mutations while online (`notifyLocalMutation()`).
 * 3. Connectivity restoration `false -> true` (`CONNECTIVITY_RESTORED`).
 * 4. Retry backoff expiration using [clock] + coroutine `delay` (deterministic under `runTest`).
 * 5. Manual sync (`triggerManualSync()` — explicitly permitted while stopped as a one-shot run).
 * 6. Trigger coalescing while a sync pass is already running (zero lost triggers).
 * 7. Exception recovery: unexpected gateway/persistence errors reset runner state so future
 *    triggers proceed cleanly without spinning; [CancellationException] always propagates.
 * 8. Lifecycle ownership: monotonic [generation] ensures stopped/restarted old runners cannot
 *    mutate state owned by newer executions.
 *
 * Explicitly scoped to single-process execution. Persistent OS-managed background
 * scheduling (`WorkManager`) is deferred and not claimed to be implemented here.
 */
class ConnectivityTriggeredSyncScheduler(
    private val connectivityMonitor: ConnectivityMonitor,
    private val syncGateway: SynchronizationGateway,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val onSyncError: ((Throwable) -> Unit)? = null
) {
    private val lock = Any()
    private var generation: Long = 0L
    private var runnerJob: Job? = null
    private var connectivityJob: Job? = null
    private var retryJob: Job? = null
    private var isSyncing: Boolean = false
    private var pendingTrigger: SyncTrigger? = null
    private var started: Boolean = false

    fun start() {
        val startGen: Long
        synchronized(lock) {
            if (started) return
            started = true
            startGen = ++generation
        }

        // Trigger on startup if already online.
        if (connectivityMonitor.isCurrentlyConnected()) {
            enqueueTrigger(SyncTrigger.STARTUP_ONLINE, expectedGeneration = startGen)
        }

        var previouslyConnected = connectivityMonitor.isCurrentlyConnected()
        val job = scope.launch {
            connectivityMonitor.isConnected
                .distinctUntilChanged()
                .collect { connected ->
                    val restored = !previouslyConnected && connected
                    previouslyConnected = connected
                    if (restored) {
                        enqueueTrigger(SyncTrigger.CONNECTIVITY_RESTORED, expectedGeneration = startGen)
                    } else if (!connected) {
                        cancelRetryTimer(expectedGeneration = startGen)
                    }
                }
        }
        synchronized(lock) {
            if (generation == startGen && started) {
                connectivityJob = job
            } else {
                job.cancel()
            }
        }
    }

    fun stop() {
        val jobsToCancel: List<Job?>
        synchronized(lock) {
            started = false
            generation++
            isSyncing = false
            pendingTrigger = null
            jobsToCancel = listOf(connectivityJob, retryJob, runnerJob)
            connectivityJob = null
            retryJob = null
            runnerJob = null
        }
        jobsToCancel.forEach { it?.cancel() }
    }

    fun notifyLocalMutation() {
        if (connectivityMonitor.isCurrentlyConnected()) {
            enqueueTrigger(SyncTrigger.LOCAL_MUTATION)
        }
    }

    /**
     * Manual sync is explicitly permitted while stopped as a one-shot run (P2-009).
     * Stopping or restarting the scheduler invalidates its generation so it cannot
     * interfere with subsequent runs.
     */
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

    private fun enqueueTrigger(trigger: SyncTrigger, expectedGeneration: Long? = null) {
        val runGeneration: Long
        val shouldLaunch = synchronized(lock) {
            if (expectedGeneration != null && generation != expectedGeneration) return
            if (!started && trigger != SyncTrigger.MANUAL) return
            runGeneration = generation
            if (isSyncing) {
                // Coalesce while preserving the first pending trigger.
                pendingTrigger = pendingTrigger ?: trigger
                false
            } else {
                isSyncing = true
                true
            }
        }

        if (shouldLaunch) {
            cancelRetryTimer(expectedGeneration = runGeneration)
            val job = scope.launch {
                drainTriggers(trigger, runGeneration)
            }
            synchronized(lock) {
                if (generation == runGeneration && isSyncing) {
                    runnerJob = job
                }
            }
        }
    }

    private suspend fun drainTriggers(initialTrigger: SyncTrigger, runGeneration: Long) {
        var nextTrigger: SyncTrigger? = initialTrigger
        try {
            while (nextTrigger != null) {
                val summary = syncGateway.synchronize(nextTrigger)

                val followUp = synchronized(lock) {
                    if (generation != runGeneration) return
                    val queued = pendingTrigger
                    pendingTrigger = null
                    queued
                }

                if (followUp == null) {
                    scheduleRetryIfNeeded(summary.earliestNextRetryAtEpochMs, runGeneration)
                }
                nextTrigger = followUp
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            // Unexpected gateway/persistence exception: clear pending state to avoid
            // tight failure loops while allowing subsequent triggers to recover cleanly (P1-014).
            onSyncError?.invoke(t)
        } finally {
            synchronized(lock) {
                if (generation == runGeneration) {
                    isSyncing = false
                    pendingTrigger = null
                    runnerJob = null
                }
            }
        }
    }

    private fun scheduleRetryIfNeeded(earliestRetryAtEpochMs: Long?, runGeneration: Long) {
        if (earliestRetryAtEpochMs == null) return
        if (!connectivityMonitor.isCurrentlyConnected()) return

        val now = clock.nowEpochMs()
        // P1-019: Never schedule a zero-delay retry loop for already-expired deadlines.
        if (earliestRetryAtEpochMs <= now) return
        val delayMs = earliestRetryAtEpochMs - now

        synchronized(lock) {
            if (generation != runGeneration || !started) return
            retryJob?.cancel()
            retryJob = scope.launch {
                delay(delayMs)
                if (connectivityMonitor.isCurrentlyConnected()) {
                    enqueueTrigger(SyncTrigger.RETRY_BACKOFF_ELAPSED, expectedGeneration = runGeneration)
                }
            }
        }
    }

    private fun cancelRetryTimer(expectedGeneration: Long? = null) {
        val jobToCancel = synchronized(lock) {
            if (expectedGeneration != null && generation != expectedGeneration) return
            val existing = retryJob
            retryJob = null
            existing
        }
        jobToCancel?.cancel()
    }
}
