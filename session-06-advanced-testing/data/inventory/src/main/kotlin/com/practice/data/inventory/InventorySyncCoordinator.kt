package com.practice.data.inventory

import androidx.room.withTransaction
import com.practice.core.domain.inventory.Clock
import com.practice.core.domain.inventory.DomainResult
import com.practice.core.domain.inventory.OperationIdGenerator
import com.practice.core.domain.inventory.RefreshSummary
import com.practice.core.domain.inventory.ResolutionAction
import com.practice.core.domain.inventory.ResolutionResult
import com.practice.core.domain.inventory.SyncStatus
import com.practice.core.domain.inventory.SyncSummary
import com.practice.core.domain.inventory.SyncTrigger
import com.practice.core.domain.inventory.SynchronizationGateway
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Shared single-process registry coordinating active coordinator owner IDs and
 * startup/runtime recovery inside one ownership boundary (P2-001, P2-005).
 *
 * Explicitly NOT multi-process protection: cross-process coordination requires
 * OS-level mechanisms (e.g., WorkManager unique work + server optimistic locking).
 */
class ActiveSyncOwnerRegistry {
    private val mutex = Mutex()
    private val activeOwners = linkedSetOf<String>()

    suspend fun <T> withOwner(ownerId: String, block: suspend () -> T): T {
        mutex.withLock { activeOwners.add(ownerId) }
        return try {
            block()
        } finally {
            withContext(NonCancellable) {
                mutex.withLock { activeOwners.remove(ownerId) }
            }
        }
    }

    suspend fun <T> withSnapshot(block: suspend (Set<String>) -> T): T =
        mutex.withLock { block(activeOwners.toSet()) }
}

/**
 * Single-process synchronization coordinator implementing:
 * - Atomic FIFO head selection + retry eligibility + claim inside ONE transaction (P1-002, P1-003, P1-009).
 * - Conditional claim-token transitions clearing `claim_token` & `owner_instance_id` on exit.
 * - Separated ACK reconciliation never overwriting newer local `products.quantity` (P1-004).
 * - Authoritative server revision + reconciliation generation guards for stale/overlapping refreshes (P1-001, P1-008).
 * - Explicit resolution actions for `FAILED_PERMANENT` and `CONFLICT` queues (P1-010).
 * - Safe owner-aware interrupted operation recovery (P2-001, P2-005).
 */
class InventorySyncCoordinator(
    private val database: InventoryDatabase,
    private val remote: RemoteInventoryDataSource,
    private val clock: Clock,
    private val idGenerator: OperationIdGenerator,
    private val ownerInstanceId: String,
    private val ownerRegistry: ActiveSyncOwnerRegistry,
    private val baseBackoffMillis: Long = DEFAULT_BASE_BACKOFF_MS,
    private val maxBackoffMillis: Long = DEFAULT_MAX_BACKOFF_MS
) : SynchronizationGateway {

    private val productDao = database.productDao()
    private val operationDao = database.pendingOperationDao()
    private val metadataDao = database.syncMetadataDao()

    private val syncMutex = Mutex()

    /**
     * Recovers `IN_PROGRESS` operations abandoned by crashed/terminated prior owners
     * without resetting rows currently owned by live executions in [ownerRegistry] (P2-005).
     */
    suspend fun recoverInterruptedOperations(): Int =
        ownerRegistry.withSnapshot { activeOwners ->
            database.withTransaction {
                if (activeOwners.isEmpty()) {
                    operationDao.recoverAllInProgress()
                } else {
                    operationDao.recoverAbandonedWithExclusion(activeOwners.toList())
                }
            }
        }

    override suspend fun synchronize(trigger: SyncTrigger): SyncSummary =
        syncMutex.withLock {
            ownerRegistry.withOwner(ownerInstanceId) {
                runSynchronizationPass(trigger)
            }
        }

    private suspend fun runSynchronizationPass(trigger: SyncTrigger): SyncSummary {
        var claimed = 0
        var synced = 0
        var retryableFailures = 0
        var permanentFailures = 0
        var conflicts = 0
        var blocked = 0
        var alreadyProcessed = 0

        val blockedProductsCounted = mutableSetOf<String>()
        val deferredProductsThisPass = mutableSetOf<String>()

        // P1-012: Drain all eligible operations in strict per-product FIFO order within one pass.
        // Products whose head is blocked, not yet retry-eligible, claimed elsewhere, or fails in this
        // pass are added to deferredProductsThisPass so we never loop infinitely on them.
        while (true) {
            val now = clock.nowEpochMs()
            val heads = operationDao.getHeadOperationPerProduct()
            var progressed = false

            for (head in heads) {
                if (head.productId in deferredProductsThisPass) continue

                val status = SyncStatus.valueOf(head.status)
                if (status == SyncStatus.FAILED_PERMANENT || status == SyncStatus.CONFLICT) {
                    if (blockedProductsCounted.add(head.productId)) blocked++
                    deferredProductsThisPass.add(head.productId)
                    continue
                }
                if (status == SyncStatus.FAILED_RETRYABLE && head.nextRetryAtEpochMs > now) {
                    deferredProductsThisPass.add(head.productId)
                    continue
                }

                // P1-016: Track claim token across the ENTIRE claim -> submit -> persist lifecycle
                // so cancellation or unexpected failure at any boundary releases the claim conditionally
                // without losing the original operationId.
                val claimToken = idGenerator.nextId()
                var claimCommitted = false

                try {
                    // Atomic claim inside a single Room transaction verifies:
                    // status eligibility + expired backoff + no earlier unresolved op + unowned claim_token (P1-009).
                    val claimedOp = database.withTransaction {
                        val updated = operationDao.tryClaimOperation(
                            operationId = head.operationId,
                            claimToken = claimToken,
                            ownerInstanceId = ownerInstanceId,
                            nowEpochMs = clock.nowEpochMs()
                        )
                        if (updated == 1) {
                            operationDao.getByOperationId(head.operationId)?.toDomain()
                        } else {
                            null
                        }
                    }

                    if (claimedOp == null) {
                        deferredProductsThisPass.add(head.productId)
                        continue
                    }
                    claimCommitted = true
                    claimed++

                    val response = try {
                        remote.submitStockUpdate(claimedOp)
                    } catch (io: IOException) {
                        RemoteStockUpdateResponse.RetryableFailure(
                            code = -1,
                            message = io.message ?: "Network unavailable"
                        )
                    }

                    when (response) {
                        is RemoteStockUpdateResponse.Acknowledged -> {
                            val applied = applyAcknowledgement(
                                operationId = claimedOp.operationId,
                                operationSequence = claimedOp.sequenceNumber,
                                productId = claimedOp.productId.value,
                                claimToken = claimToken,
                                serverRevision = response.serverRevision
                            )
                            if (applied) {
                                synced++
                                // Allow the drain loop to advance to this product's next FIFO operation.
                                progressed = true
                            } else {
                                alreadyProcessed++
                                deferredProductsThisPass.add(head.productId)
                            }
                        }

                        is RemoteStockUpdateResponse.RetryableFailure -> {
                            val backoff = computeBackoffMillis(claimedOp.attemptCount)
                            val updated = database.withTransaction {
                                operationDao.markRetryableIfClaimed(
                                    operationId = claimedOp.operationId,
                                    claimToken = claimToken,
                                    nextRetryAtEpochMs = clock.nowEpochMs() + backoff,
                                    errorMessage = response.message
                                )
                            }
                            if (updated == 1) retryableFailures++ else alreadyProcessed++
                            deferredProductsThisPass.add(head.productId)
                        }

                        is RemoteStockUpdateResponse.PermanentFailure -> {
                            val updated = database.withTransaction {
                                operationDao.markTerminalIfClaimed(
                                    operationId = claimedOp.operationId,
                                    claimToken = claimToken,
                                    terminalStatus = SyncStatus.FAILED_PERMANENT.name,
                                    errorMessage = "HTTP ${response.code}: ${response.message}"
                                )
                            }
                            if (updated == 1) permanentFailures++ else alreadyProcessed++
                            deferredProductsThisPass.add(head.productId)
                        }

                        is RemoteStockUpdateResponse.Conflict -> {
                            val updated = database.withTransaction {
                                operationDao.markTerminalIfClaimed(
                                    operationId = claimedOp.operationId,
                                    claimToken = claimToken,
                                    terminalStatus = SyncStatus.CONFLICT.name,
                                    errorMessage = "HTTP ${response.code}: ${response.message}",
                                    serverQuantity = response.serverQuantity,
                                    serverRevision = response.serverRevision
                                )
                            }
                            if (updated == 1) conflicts++ else alreadyProcessed++
                            deferredProductsThisPass.add(head.productId)
                        }
                    }
                } catch (ce: CancellationException) {
                    // Best-effort conditional release even if cancellation happened during claim commit,
                    // after remote acceptance, before ACK persistence, or during failure persistence.
                    // Conditional on claim_token so it is a guaranteed no-op if claim never committed
                    // or if ACK/terminal status already committed.
                    releaseClaimSafely(
                        operationId = head.operationId,
                        claimToken = claimToken,
                        errorMessage = if (claimCommitted) {
                            "Cancelled before local outcome persisted"
                        } else {
                            "Cancelled during claim acquisition"
                        }
                    )
                    throw ce
                } catch (t: Throwable) {
                    releaseClaimSafely(
                        operationId = head.operationId,
                        claimToken = claimToken,
                        errorMessage = t.message ?: "Unexpected failure during synchronization"
                    )
                    throw t
                }
            }

            if (!progressed) break
        }

        // P1-019: Compute retry deadline strictly from unowned FAILED_RETRYABLE FIFO heads in the future.
        val earliestRetry = operationDao.earliestFutureRetryAt(clock.nowEpochMs())
        return SyncSummary(
            trigger = trigger,
            claimedCount = claimed,
            syncedCount = synced,
            retryableFailureCount = retryableFailures,
            permanentFailureCount = permanentFailures,
            conflictCount = conflicts,
            blockedCount = blocked,
            alreadyProcessedCount = alreadyProcessed,
            earliestNextRetryAtEpochMs = earliestRetry
        )
    }

    private suspend fun releaseClaimSafely(
        operationId: String,
        claimToken: String,
        errorMessage: String
    ) {
        withContext(NonCancellable) {
            try {
                database.withTransaction {
                    operationDao.markRetryableIfClaimed(
                        operationId = operationId,
                        claimToken = claimToken,
                        nextRetryAtEpochMs = clock.nowEpochMs(),
                        errorMessage = errorMessage
                    )
                }
            } catch (_: Throwable) {
                // Best-effort release; if DB itself is closed/unusable, rely on startup recovery.
            }
        }
    }

    /**
     * Exposed so tests (e.g., IT-19 duplicate/stale ACK) can exercise the exact
     * conditional ACK transition used during synchronization.
     *
     * Never overwrites `products.quantity` (P1-004).
     * Safely rebases unsubmitted later operations (`attempt_count = 0`) to [serverRevision] (P1-018).
     */
    suspend fun applyAcknowledgement(
        operationId: String,
        operationSequence: Long,
        productId: String,
        claimToken: String,
        serverRevision: Long
    ): Boolean = database.withTransaction {
        val rowsUpdated = operationDao.markSyncedIfClaimed(
            operationId = operationId,
            claimToken = claimToken
        )
        if (rowsUpdated != 1) {
            return@withTransaction false
        }
        metadataDao.ensureInitialized()
        metadataDao.bumpReconciliationGeneration()
        val generation = metadataDao.get()?.reconciliationGeneration ?: 0L
        productDao.recordOperationAcknowledgement(
            productId = productId,
            opSeq = operationSequence,
            serverRevision = serverRevision,
            reconciliationGen = generation
        )
        operationDao.rebaseUnsubmittedOperations(
            productId = productId,
            newBaseServerRevision = serverRevision
        )
        true
    }

    /**
     * Refreshes inventory from the remote source using BOTH:
     * 1. Unresolved operation protection (`PENDING`, `IN_PROGRESS`, `FAILED_RETRYABLE`, `FAILED_PERMANENT`, `CONFLICT`).
     * 2. Authoritative `serverRevision` + `reconciliationGeneration` + `refreshOrder` guards
     *    so stale or out-of-order responses never revert newer local or synced state (P1-001, P1-008).
     */
    override suspend fun refreshFromRemote(): DomainResult<RefreshSummary> {
        // P1-013: Allocate refresh order from persistent storage (sync_metadata row id=2)
        // so ordering survives coordinator recreation and database close/reopen.
        val (refreshOrder, startMeta) = database.withTransaction {
            metadataDao.ensureInitialized()
            metadataDao.ensureRefreshSequenceInitialized()
            metadataDao.bumpRefreshSequence()
            val seq = metadataDao.getRefreshSequence() ?: 1L
            val meta = metadataDao.get() ?: SyncMetadataEntity()
            seq to meta
        }

        val remoteSnapshots = try {
            remote.fetchProducts()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            return DomainResult.Failure(e.message ?: "Remote refresh failed", e)
        }

        return try {
            val summary = database.withTransaction {
                metadataDao.ensureInitialized()
                val currentMeta = metadataDao.get() ?: SyncMetadataEntity()

                // P2-010: Reject the ENTIRE out-of-order stale refresh before inserting
                // previously unknown products or updating existing rows.
                if (refreshOrder < currentMeta.lastRefreshOrder) {
                    return@withTransaction RefreshSummary(
                        fetchedCount = remoteSnapshots.size,
                        appliedCount = 0,
                        skippedUnresolvedCount = 0,
                        skippedStaleCount = remoteSnapshots.size
                    )
                }

                val unresolvedIds = operationDao.getProductIdsWithUnresolvedOps().toSet()

                var applied = 0
                var skippedUnresolved = 0
                var skippedStale = 0

                metadataDao.bumpReconciliationGeneration()
                val nextGen = metadataDao.get()?.reconciliationGeneration ?: (currentMeta.reconciliationGeneration + 1)

                for (snapshot in remoteSnapshots) {
                    val existing = productDao.getById(snapshot.id)

                    if (existing != null && snapshot.id in unresolvedIds) {
                        skippedUnresolved++
                        continue
                    }

                    if (existing != null) {
                        val isOlderServerRevision = snapshot.serverRevision < existing.serverRevision
                        val localMutatedSinceRefreshStart =
                            existing.localMutationSeq > startMeta.localMutationCounter
                        val reconciledAfterRefreshStart =
                            existing.lastReconciliationGen > startMeta.reconciliationGeneration &&
                                snapshot.serverRevision <= existing.serverRevision

                        val isUnchangedSnapshot =
                            snapshot.serverRevision == existing.serverRevision &&
                                snapshot.quantity == existing.quantity &&
                                snapshot.name == existing.name &&
                                snapshot.lowStockThreshold == existing.lowStockThreshold &&
                                snapshot.updatedAtEpochMs == existing.updatedAtEpochMs

                        if (isOlderServerRevision ||
                            localMutatedSinceRefreshStart ||
                            reconciledAfterRefreshStart
                        ) {
                            skippedStale++
                            continue
                        }
                        if (isUnchangedSnapshot) {
                            continue
                        }
                    }

                    val updatedProduct = ProductEntity(
                        id = snapshot.id,
                        name = snapshot.name,
                        quantity = snapshot.quantity,
                        lowStockThreshold = snapshot.lowStockThreshold,
                        updatedAtEpochMs = snapshot.updatedAtEpochMs,
                        localMutationSeq = existing?.localMutationSeq ?: 0L,
                        lastSyncedOperationSeq = existing?.lastSyncedOperationSeq ?: 0L,
                        serverRevision = snapshot.serverRevision,
                        lastReconciliationGen = nextGen
                    )
                    // Use UPDATE for existing rows so ON DELETE CASCADE on pending_stock_operations
                    // is never triggered by SQLite's INSERT OR REPLACE semantics.
                    if (existing != null) {
                        productDao.update(updatedProduct)
                    } else {
                        productDao.upsert(updatedProduct)
                    }
                    applied++
                }

                metadataDao.advanceLastRefreshOrder(refreshOrder)

                RefreshSummary(
                    fetchedCount = remoteSnapshots.size,
                    appliedCount = applied,
                    skippedUnresolvedCount = skippedUnresolved,
                    skippedStaleCount = skippedStale
                )
            }
            DomainResult.Success(summary)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            DomainResult.Failure(e.message ?: "Failed to reconcile remote refresh", e)
        }
    }

    /**
     * Explicit resolution policy for `FAILED_PERMANENT` and `CONFLICT` operations (P1-010, P1-017).
     *
     * Marks rejected/discarded operations as `DISCARDED` (never falsely `SYNCED`).
     * When no later unresolved operations exist and authoritative server state is known,
     * reconciles `products.quantity` and `serverRevision`. When authoritative server state
     * is unavailable, returns `requiresRefresh = true` so callers know a refresh is required.
     */
    override suspend fun resolveOperation(
        operationId: String,
        action: ResolutionAction
    ): ResolutionResult = database.withTransaction {
        val op = operationDao.getByOperationId(operationId)
            ?: return@withTransaction ResolutionResult.NotFound(operationId)

        val currentStatus = SyncStatus.valueOf(op.status)
        if (currentStatus != SyncStatus.FAILED_PERMANENT && currentStatus != SyncStatus.CONFLICT) {
            return@withTransaction ResolutionResult.InvalidState(operationId, currentStatus)
        }

        metadataDao.ensureInitialized()
        metadataDao.bumpReconciliationGeneration()
        val gen = metadataDao.get()?.reconciliationGeneration ?: 0L
        val unresolvedForProduct = operationDao.countUnresolvedForProduct(op.productId)
        val hasLaterOperations = unresolvedForProduct > 1

        var requiresRefresh = false

        when (action) {
            ResolutionAction.AcceptServerState,
            ResolutionAction.DiscardLocalIntent -> {
                val note = if (action is ResolutionAction.AcceptServerState) {
                    "Resolved: accepted server state"
                } else {
                    "Resolved: local intent discarded"
                }
                operationDao.markDiscarded(operationId, note)

                if (!hasLaterOperations) {
                    if (op.conflictServerQuantity != null && op.conflictServerRevision != null) {
                        val existing = productDao.getById(op.productId)
                        if (existing != null) {
                            // Use UPDATE (not REPLACE) so SQLite does not DELETE+INSERT and
                            // cascade-delete the DISCARDED operation audit row.
                            productDao.update(
                                existing.copy(
                                    quantity = op.conflictServerQuantity,
                                    serverRevision = maxOf(existing.serverRevision, op.conflictServerRevision),
                                    lastReconciliationGen = gen
                                )
                            )
                        }
                    } else {
                        // Authoritative server quantity is not stored locally (e.g. FAILED_PERMANENT
                        // 422 response without server snapshot). Caller must run refreshFromRemote().
                        requiresRefresh = true
                    }
                } else if (op.conflictServerRevision != null) {
                    productDao.recordOperationAcknowledgement(
                        productId = op.productId,
                        opSeq = op.sequenceNumber,
                        serverRevision = op.conflictServerRevision,
                        reconciliationGen = gen
                    )
                    operationDao.rebaseUnsubmittedOperations(
                        productId = op.productId,
                        newBaseServerRevision = op.conflictServerRevision
                    )
                }
            }

            is ResolutionAction.RetryWithCorrectedQuantity -> {
                val newOpId = idGenerator.nextId()
                val now = clock.nowEpochMs()
                operationDao.requeueWithCorrection(
                    oldOperationId = operationId,
                    newOperationId = newOpId,
                    correctedQuantity = action.correctedQuantity.value,
                    nowEpochMs = now
                )
                if (!hasLaterOperations) {
                    metadataDao.bumpLocalMutationAndGeneration()
                    val meta = metadataDao.get() ?: SyncMetadataEntity()
                    productDao.applyLocalQuantityUpdate(
                        productId = op.productId,
                        quantity = action.correctedQuantity.value,
                        updatedAtEpochMs = now,
                        localMutationSeq = meta.localMutationCounter,
                        reconciliationGen = meta.reconciliationGeneration
                    )
                }
                return@withTransaction ResolutionResult.Resolved(
                    operationId = newOpId,
                    productId = com.practice.core.domain.inventory.ProductId(op.productId)
                )
            }
        }

        ResolutionResult.Resolved(
            operationId = operationId,
            productId = com.practice.core.domain.inventory.ProductId(op.productId),
            requiresRefresh = requiresRefresh
        )
    }

    private fun computeBackoffMillis(attemptCount: Int): Long {
        val shift = (attemptCount - 1).coerceIn(0, 10)
        return (baseBackoffMillis * (1L shl shift)).coerceAtMost(maxBackoffMillis)
    }

    companion object {
        const val DEFAULT_BASE_BACKOFF_MS = 1_000L
        const val DEFAULT_MAX_BACKOFF_MS = 60_000L
    }
}
