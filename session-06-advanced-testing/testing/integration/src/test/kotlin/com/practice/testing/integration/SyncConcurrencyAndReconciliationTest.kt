package com.practice.testing.integration

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.practice.core.domain.inventory.DomainResult
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
import com.practice.core.domain.inventory.ResolutionAction
import com.practice.core.domain.inventory.ResolutionResult
import com.practice.core.domain.inventory.StockUpdateResult
import com.practice.core.domain.inventory.SyncStatus
import com.practice.core.domain.inventory.SyncTrigger
import com.practice.core.testing.FakeClock
import com.practice.core.testing.FakeConnectivityMonitor
import com.practice.core.testing.FakeOperationIdGenerator
import com.practice.data.inventory.ActiveSyncOwnerRegistry
import com.practice.data.inventory.ConnectivityTriggeredSyncScheduler
import com.practice.data.inventory.InventoryDatabase
import com.practice.data.inventory.InventorySyncCoordinator
import com.practice.data.inventory.OfflineFirstInventoryRepository
import com.practice.data.inventory.RemoteProductSnapshot
import com.practice.data.inventory.RemoteStockUpdateResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Extended regression tests covering mandatory review findings:
 * - P1-001 (`IT-16`, `IT-17`): FAILED_RETRYABLE / CONFLICT / FAILED_PERMANENT & snapshot token protection
 * - P1-002 (`IT-18`, `IT-19`): Concurrent claim protection & duplicate/stale ACK rejection
 * - P1-003 (`IT-20`, `IT-21`): Equal-timestamp deterministic FIFO & head blocking per product
 * - P1-004 (`IT-23`): Older ACK preserving newer local quantity (100 -> 80 -> 60 -> ACK(80) -> stays 60)
 * - P1-008 (`IT-25`..`IT-27`): Complete remote refresh reconciliation & out-of-order overlapping refreshes
 * - P1-009 (`IT-28`): Independently constructed coordinators competing for the same product
 * - P1-010 (`RES-01`..`RES-03`): Explicit resolution for CONFLICT / FAILED_PERMANENT
 * - P1-011 (`SCHED-01`..`SCHED-03`): Startup online, local mutation, trigger coalescing, retry backoff
 * - P2-001 / P2-005 (`IT-22`): Owner-safe interrupted operation recovery
 * - Cancellation (`IT-24`): Cancellation during remote request releases claim safely
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SyncConcurrencyAndReconciliationTest {

    private lateinit var database: InventoryDatabase
    private lateinit var clock: FakeClock
    private lateinit var idGen: FakeOperationIdGenerator
    private lateinit var remote: FakeInventoryRemoteDataSource
    private lateinit var repository: OfflineFirstInventoryRepository
    private lateinit var ownerRegistry: ActiveSyncOwnerRegistry
    private lateinit var coordinator: InventorySyncCoordinator

    private val serverP1 = RemoteProductSnapshot("P001", "USB-C Dock", 100, 10, 1_700_000_000_000L, 1L)
    private val serverP2 = RemoteProductSnapshot("P002", "Keyboard", 20, 5, 1_700_000_000_000L, 1L)

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            InventoryDatabase::class.java
        ).allowMainThreadQueries().build()
        clock = FakeClock(1_700_000_000_000L)
        idGen = FakeOperationIdGenerator("op")
        remote = FakeInventoryRemoteDataSource(listOf(serverP1, serverP2))
        ownerRegistry = ActiveSyncOwnerRegistry()
        repository = OfflineFirstInventoryRepository(database, clock, idGen)
        coordinator = InventorySyncCoordinator(
            database = database,
            remote = remote,
            clock = clock,
            idGenerator = idGen,
            ownerInstanceId = "owner-A",
            ownerRegistry = ownerRegistry
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `IT-16 - FAILED_RETRYABLE, FAILED_PERMANENT, and CONFLICT rows are protected from remote refresh`() = runTest {
        coordinator.refreshFromRemote()
        repository.updateStock(ProductId("P001"), Quantity(80))
        repository.updateStock(ProductId("P002"), Quantity(12))

        remote.isOffline = true
        coordinator.synchronize(SyncTrigger.MANUAL) // P001 & P002 -> FAILED_RETRYABLE
        remote.isOffline = false

        val refresh1 = (coordinator.refreshFromRemote() as DomainResult.Success).data
        assertEquals(2, refresh1.skippedUnresolvedCount)

        // Move P001 to FAILED_PERMANENT and P002 to CONFLICT.
        clock.advanceBy(10_000L)
        remote.nextSubmitResponseByProduct["P001"] = RemoteStockUpdateResponse.PermanentFailure(422, "Bad qty")
        remote.nextSubmitResponseByProduct["P002"] = RemoteStockUpdateResponse.Conflict(409, 50, 9L, "Conflict")
        coordinator.synchronize(SyncTrigger.MANUAL)

        val refresh2 = (coordinator.refreshFromRemote() as DomainResult.Success).data
        assertEquals(2, refresh2.skippedUnresolvedCount)

        val products = (repository.getProducts() as DomainResult.Success).data.associateBy { it.id }
        assertEquals(Quantity(80), products[ProductId("P001")]?.quantity)
        assertEquals(Quantity(12), products[ProductId("P002")]?.quantity)
    }

    @Test
    fun `IT-17 - stale refresh started before local mutation is discarded even after mutation syncs`() = runTest {
        coordinator.refreshFromRemote()

        val fetchGate = CompletableDeferred<Unit>()
        remote.fetchGate = fetchGate
        remote.customFetchHook = { listOf(serverP1.copy(quantity = 100, serverRevision = 1L)) }

        val refreshJob = async { coordinator.refreshFromRemote() }
        runCurrent()

        // While refresh is suspended, local mutation updates to 70 and syncs to serverRevision = 2.
        repository.updateStock(ProductId("P001"), Quantity(70))
        coordinator.synchronize(SyncTrigger.LOCAL_MUTATION)
        assertEquals(SyncStatus.SYNCED, repository.observeSyncOperations().first().single().status)

        // Now stale refresh returns old quantity 100 (rev 1).
        fetchGate.complete(Unit)
        val refreshResult = (refreshJob.await() as DomainResult.Success).data
        assertEquals(1, refreshResult.skippedStaleCount)

        val local = (repository.getProducts() as DomainResult.Success).data.first { it.id == ProductId("P001") }
        assertEquals(Quantity(70), local.quantity)
    }

    @Test
    fun `IT-18 - concurrent synchronize calls on same coordinator claim operation only once`() = runTest {
        coordinator.refreshFromRemote()
        repository.updateStock(ProductId("P001"), Quantity(50))

        val gate = CompletableDeferred<Unit>()
        remote.submitGate = gate

        val first = async { coordinator.synchronize(SyncTrigger.MANUAL) }
        val second = async { coordinator.synchronize(SyncTrigger.CONNECTIVITY_RESTORED) }
        runCurrent()

        gate.complete(Unit)
        val s1 = first.await()
        val s2 = second.await()

        assertEquals(1, s1.claimedCount + s2.claimedCount)
        assertEquals(1, remote.submittedOperationIds.size)
    }

    @Test
    fun `IT-19 - duplicate or stale ACK with mismatched claimToken is ignored`() = runTest {
        coordinator.refreshFromRemote()
        val op = repository.updateStock(ProductId("P001"), Quantity(60)) as StockUpdateResult.AcceptedLocally

        // Claim with real token.
        val claimed = database.pendingOperationDao().tryClaimOperation(
            operationId = op.operationId,
            claimToken = "active-token",
            ownerInstanceId = "owner-A",
            nowEpochMs = clock.nowEpochMs()
        )
        assertEquals(1, claimed)

        // Stale ACK with wrong token must be ignored.
        val staleApplied = coordinator.applyAcknowledgement(
            operationId = op.operationId,
            operationSequence = op.sequenceNumber,
            productId = "P001",
            claimToken = "wrong-token",
            serverRevision = 2L
        )
        assertFalse(staleApplied)
        assertEquals(SyncStatus.IN_PROGRESS, repository.observeSyncOperations().first().single().status)

        // Matching ACK succeeds once; second duplicate returns false.
        val validApplied = coordinator.applyAcknowledgement(
            operationId = op.operationId,
            operationSequence = op.sequenceNumber,
            productId = "P001",
            claimToken = "active-token",
            serverRevision = 2L
        )
        assertTrue(validApplied)
        val duplicateApplied = coordinator.applyAcknowledgement(
            operationId = op.operationId,
            operationSequence = op.sequenceNumber,
            productId = "P001",
            claimToken = "active-token",
            serverRevision = 2L
        )
        assertFalse(duplicateApplied)
    }

    @Test
    fun `IT-20 - equal timestamps preserve strict FIFO order via monotonic sequenceNumber`() = runTest {
        coordinator.refreshFromRemote()
        // Clock does NOT advance between updates -> identical createdAtEpochMs.
        val op1 = repository.updateStock(ProductId("P001"), Quantity(90)) as StockUpdateResult.AcceptedLocally
        val op2 = repository.updateStock(ProductId("P001"), Quantity(70)) as StockUpdateResult.AcceptedLocally
        val op3 = repository.updateStock(ProductId("P001"), Quantity(50)) as StockUpdateResult.AcceptedLocally

        assertTrue(op1.sequenceNumber < op2.sequenceNumber && op2.sequenceNumber < op3.sequenceNumber)

        repeat(3) { coordinator.synchronize(SyncTrigger.MANUAL) }
        assertEquals(listOf(op1.operationId, op2.operationId, op3.operationId), remote.submittedOperationIds)
        assertEquals(50, remote.getServerSnapshot("P001")?.quantity)
    }

    @Test
    fun `IT-21 - earlier FAILED_RETRYABLE op blocks later same-product ops while other products proceed`() = runTest {
        coordinator.refreshFromRemote()
        val p1Op1 = repository.updateStock(ProductId("P001"), Quantity(80)) as StockUpdateResult.AcceptedLocally
        val p1Op2 = repository.updateStock(ProductId("P001"), Quantity(60)) as StockUpdateResult.AcceptedLocally
        val p2Op1 = repository.updateStock(ProductId("P002"), Quantity(15)) as StockUpdateResult.AcceptedLocally

        // First op for P001 fails retryably.
        remote.nextSubmitResponse = RemoteStockUpdateResponse.RetryableFailure(503, "Temp error")
        val pass1 = coordinator.synchronize(SyncTrigger.MANUAL)
        assertEquals(1, pass1.retryableFailureCount)
        assertEquals(1, pass1.syncedCount) // P002 succeeded!

        // Immediately run again before backoff elapses -> P001 op2 must stay blocked behind op1.
        val pass2 = coordinator.synchronize(SyncTrigger.MANUAL)
        assertEquals(0, pass2.claimedCount)

        val ops = repository.observeSyncOperations().first().associateBy { it.operationId }
        assertEquals(SyncStatus.FAILED_RETRYABLE, ops[p1Op1.operationId]?.status)
        assertEquals(SyncStatus.PENDING, ops[p1Op2.operationId]?.status)
        assertEquals(SyncStatus.SYNCED, ops[p2Op1.operationId]?.status)
    }

    @Test
    fun `IT-22 - owner-aware recovery preserves active IN_PROGRESS row and resets abandoned row`() = runTest {
        coordinator.refreshFromRemote()
        val abandonedOp = repository.updateStock(ProductId("P001"), Quantity(80)) as StockUpdateResult.AcceptedLocally
        val activeOp = repository.updateStock(ProductId("P002"), Quantity(10)) as StockUpdateResult.AcceptedLocally

        database.pendingOperationDao().tryClaimOperation(abandonedOp.operationId, "t1", "dead-owner", clock.nowEpochMs())
        database.pendingOperationDao().tryClaimOperation(activeOp.operationId, "t2", "live-owner", clock.nowEpochMs())

        val recovered = ownerRegistry.withOwner("live-owner") {
            coordinator.recoverInterruptedOperations()
        }
        assertEquals(1, recovered)

        val ops = repository.observeSyncOperations().first().associateBy { it.operationId }
        assertEquals(SyncStatus.PENDING, ops[abandonedOp.operationId]?.status)
        assertEquals(SyncStatus.IN_PROGRESS, ops[activeOp.operationId]?.status)
    }

    @Test
    fun `IT-23 - P1-004 older ACK preserves newer local quantity (100 to 80 to 60, ACK 80 keeps 60)`() = runTest {
        coordinator.refreshFromRemote()
        val opA = repository.updateStock(ProductId("P001"), Quantity(80)) as StockUpdateResult.AcceptedLocally
        val opB = repository.updateStock(ProductId("P001"), Quantity(60)) as StockUpdateResult.AcceptedLocally

        // Claim and acknowledge ONLY opA directly so we isolate the older-ACK invariant
        // (since P1-012 drains both ops in a single synchronize() pass).
        assertEquals(
            1,
            database.pendingOperationDao().tryClaimOperation(opA.operationId, "claim-A", "owner-A", clock.nowEpochMs())
        )
        assertTrue(
            coordinator.applyAcknowledgement(
                operationId = opA.operationId,
                operationSequence = opA.sequenceNumber,
                productId = "P001",
                claimToken = "claim-A",
                serverRevision = 2L
            )
        )

        val opsAfterA = repository.observeSyncOperations().first().associateBy { it.operationId }
        assertEquals(SyncStatus.SYNCED, opsAfterA[opA.operationId]?.status)
        assertEquals(SyncStatus.PENDING, opsAfterA[opB.operationId]?.status)

        // CRITICAL ASSERTION: Local quantity MUST remain 60 (never reverted to 80 by opA's ACK).
        val localAfterA = (repository.getProducts() as DomainResult.Success).data.first { it.id == ProductId("P001") }
        assertEquals(Quantity(60), localAfterA.quantity)

        // Advance simulated server to rev 2 to match opA's direct ACK before syncing rebased opB.
        remote.setServerSnapshot(serverP1.copy(quantity = 80, serverRevision = 2L))

        // Next sync reconciles rebased opB -> server and local converge at 60.
        val pass2 = coordinator.synchronize(SyncTrigger.MANUAL)
        assertEquals(1, pass2.syncedCount)
        assertEquals(60, remote.getServerSnapshot("P001")?.quantity)
        val localAfterB = (repository.getProducts() as DomainResult.Success).data.first { it.id == ProductId("P001") }
        assertEquals(Quantity(60), localAfterB.quantity)
    }

    @Test
    fun `IT-24 - cancellation during remote request rethrows CancellationException and releases claim`() = runTest {
        coordinator.refreshFromRemote()
        val op = repository.updateStock(ProductId("P001"), Quantity(33)) as StockUpdateResult.AcceptedLocally

        val submitted = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        remote.onBeforeSubmit = { submitted.complete(Unit) }
        remote.submitGate = gate

        val syncJob = async { coordinator.synchronize(SyncTrigger.MANUAL) }
        submitted.await()
        assertEquals(SyncStatus.IN_PROGRESS, repository.observeSyncOperations().first().single().status)

        syncJob.cancel(CancellationException("User left screen"))
        var caught = false
        try {
            syncJob.await()
        } catch (_: CancellationException) {
            caught = true
        }
        assertTrue(caught)

        val afterCancel = repository.observeSyncOperations().first().single()
        assertEquals(SyncStatus.FAILED_RETRYABLE, afterCancel.status)
        assertEquals(null, afterCancel.claimToken)
        assertEquals(op.operationId, afterCancel.operationId)
    }

    @Test
    fun `IT-25 - P1-008 refresh started AFTER opA persisted but returning old rev 1 does not revert synced qty 80`() = runTest {
        coordinator.refreshFromRemote()
        repository.updateStock(ProductId("P001"), Quantity(80))

        // Refresh starts AFTER opA is persisted, capturing server rev 1 / qty 100.
        val fetchGate = CompletableDeferred<Unit>()
        remote.fetchGate = fetchGate
        remote.customFetchHook = { listOf(serverP1.copy(quantity = 100, serverRevision = 1L)) }
        val refreshJob = async { coordinator.refreshFromRemote() }
        runCurrent()

        // opA syncs to serverRevision = 2, qty = 80 and becomes SYNCED (zero unresolved ops left).
        coordinator.synchronize(SyncTrigger.LOCAL_MUTATION)
        assertEquals(SyncStatus.SYNCED, repository.observeSyncOperations().first().single().status)

        // Now the earlier refresh returns qty 100, rev 1.
        fetchGate.complete(Unit)
        val summary = (refreshJob.await() as DomainResult.Success).data
        assertEquals(1, summary.skippedStaleCount)

        val local = (repository.getProducts() as DomainResult.Success).data.first { it.id == ProductId("P001") }
        assertEquals(Quantity(80), local.quantity)
        assertEquals(2L, local.serverRevision)
    }

    @Test
    fun `IT-26 - P1-008 overlapping refreshes completing out of order keep newer server revision`() = runTest {
        coordinator.refreshFromRemote()

        val slowGate = CompletableDeferred<Unit>()
        val fastGate = CompletableDeferred<Unit>()
        var callCount = 0
        remote.customFetchHook = {
            if (++callCount == 1) {
                slowGate.await()
                listOf(serverP1.copy(quantity = 75, serverRevision = 2L))
            } else {
                fastGate.await()
                listOf(serverP1.copy(quantity = 50, serverRevision = 3L))
            }
        }

        val slowRefresh = async { coordinator.refreshFromRemote() }
        runCurrent()
        val fastRefresh = async { coordinator.refreshFromRemote() }
        runCurrent()

        // Newer refresh finishes first (rev 3, qty 50).
        fastGate.complete(Unit)
        assertEquals(1, (fastRefresh.await() as DomainResult.Success).data.appliedCount)

        // Older refresh finishes second (rev 2, qty 75) -> must be dropped.
        slowGate.complete(Unit)
        assertEquals(1, (slowRefresh.await() as DomainResult.Success).data.skippedStaleCount)

        val local = (repository.getProducts() as DomainResult.Success).data.first { it.id == ProductId("P001") }
        assertEquals(Quantity(50), local.quantity)
        assertEquals(3L, local.serverRevision)
    }

    @Test
    fun `IT-27 - P1-008 newer authoritative server revision updates unconflicted local product`() = runTest {
        coordinator.refreshFromRemote()
        remote.setServerSnapshot(serverP1.copy(quantity = 42, serverRevision = 4L))

        val summary = (coordinator.refreshFromRemote() as DomainResult.Success).data
        assertEquals(1, summary.appliedCount)

        val local = (repository.getProducts() as DomainResult.Success).data.first { it.id == ProductId("P001") }
        assertEquals(Quantity(42), local.quantity)
        assertEquals(4L, local.serverRevision)
    }

    @Test
    fun `IT-28 - P1-009 independently constructed coordinators competing for same product claim operation once`() = runTest {
        coordinator.refreshFromRemote()
        repository.updateStock(ProductId("P001"), Quantity(55))

        val coordinator2 = InventorySyncCoordinator(
            database = database,
            remote = remote,
            clock = clock,
            idGenerator = FakeOperationIdGenerator("c2"),
            ownerInstanceId = "owner-B",
            ownerRegistry = ownerRegistry
        )

        val gate = CompletableDeferred<Unit>()
        remote.submitGate = gate

        val j1 = async { coordinator.synchronize(SyncTrigger.MANUAL) }
        runCurrent()
        val j2 = async { coordinator2.synchronize(SyncTrigger.MANUAL) }
        runCurrent()

        gate.complete(Unit)
        val s1 = j1.await()
        val s2 = j2.await()

        assertEquals(1, s1.claimedCount + s2.claimedCount)
        assertEquals(1, remote.submittedOperationIds.size)
        assertEquals(55, remote.getServerSnapshot("P001")?.quantity)
    }

    @Test
    fun `RES-01 - accepting server state on CONFLICT resolves queue and updates product`() = runTest {
        coordinator.refreshFromRemote()
        val op = repository.updateStock(ProductId("P001"), Quantity(80)) as StockUpdateResult.AcceptedLocally

        remote.nextSubmitResponse = RemoteStockUpdateResponse.Conflict(
            code = 409,
            serverQuantity = 95,
            serverRevision = 5L,
            message = "Modified remotely"
        )
        coordinator.synchronize(SyncTrigger.MANUAL)

        val res = coordinator.resolveOperation(op.operationId, ResolutionAction.AcceptServerState)
        assertTrue(res is ResolutionResult.Resolved)
        assertFalse(repository.observeBlockedQueueStatus().first().hasBlockedOperations)
        assertEquals(
            SyncStatus.DISCARDED,
            repository.observeSyncOperations().first().single { it.operationId == op.operationId }.status
        )

        val product = (repository.getProducts() as DomainResult.Success).data.first { it.id == ProductId("P001") }
        assertEquals(Quantity(95), product.quantity)
        assertEquals(5L, product.serverRevision)
    }

    @Test
    fun `RES-02 - RetryWithCorrectedQuantity re-queues blocked op with new idempotency key and unblocks later ops`() = runTest {
        coordinator.refreshFromRemote()
        val badOp = repository.updateStock(ProductId("P001"), Quantity(999)) as StockUpdateResult.AcceptedLocally
        val laterOp = repository.updateStock(ProductId("P001"), Quantity(20)) as StockUpdateResult.AcceptedLocally

        remote.nextSubmitResponse = RemoteStockUpdateResponse.PermanentFailure(422, "Exceeds warehouse capacity")
        coordinator.synchronize(SyncTrigger.MANUAL)

        val resolved = coordinator.resolveOperation(
            badOp.operationId,
            ResolutionAction.RetryWithCorrectedQuantity(Quantity(45))
        ) as ResolutionResult.Resolved

        assertTrue(resolved.operationId != badOp.operationId)
        assertFalse(repository.observeBlockedQueueStatus().first().hasBlockedOperations)

        // Corrected op syncs first, then laterOp syncs right after it.
        coordinator.synchronize(SyncTrigger.MANUAL)
        coordinator.synchronize(SyncTrigger.MANUAL)

        assertEquals(
            listOf(badOp.operationId, resolved.operationId, laterOp.operationId),
            remote.submittedOperationIds
        )
        assertEquals(20, remote.getServerSnapshot("P001")?.quantity)
    }

    @Test
    fun `RES-03 - DiscardLocalIntent unblocks subsequent pending operation`() = runTest {
        coordinator.refreshFromRemote()
        val badOp = repository.updateStock(ProductId("P001"), Quantity(999)) as StockUpdateResult.AcceptedLocally
        repository.updateStock(ProductId("P001"), Quantity(35))

        remote.nextSubmitResponse = RemoteStockUpdateResponse.PermanentFailure(422, "Rejected")
        coordinator.synchronize(SyncTrigger.MANUAL)

        val resolved = coordinator.resolveOperation(badOp.operationId, ResolutionAction.DiscardLocalIntent)
        assertTrue(resolved is ResolutionResult.Resolved)
        assertEquals(
            SyncStatus.DISCARDED,
            repository.observeSyncOperations().first().single { it.operationId == badOp.operationId }.status
        )

        val next = coordinator.synchronize(SyncTrigger.MANUAL)
        assertEquals(1, next.syncedCount)
        assertEquals(35, remote.getServerSnapshot("P001")?.quantity)
    }

    @Test
    fun `SCHED-01 - P1-011 scheduler handles startup online, local mutation coalescing, and retry backoff`() = runTest {
        coordinator.refreshFromRemote()
        repository.updateStock(ProductId("P001"), Quantity(85))
        remote.isOffline = true

        val connectivity = FakeConnectivityMonitor(initialConnected = true)
        val scheduler = ConnectivityTriggeredSyncScheduler(
            connectivityMonitor = connectivity,
            syncGateway = coordinator,
            clock = clock,
            scope = backgroundScope
        )
        scheduler.start()
        runCurrent()
        scheduler.awaitIdle()

        // Startup while already online fired attempt #1 (failed offline, scheduled 1000ms retry).
        assertEquals(1, remote.submittedOperationIds.size)

        // Bring remote back online, advance virtual time past backoff -> retry fires automatically.
        remote.isOffline = false
        clock.advanceBy(1_000L)
        advanceTimeBy(1_000L)
        runCurrent()
        scheduler.awaitIdle()

        assertEquals(2, remote.submittedOperationIds.size)
        assertEquals(SyncStatus.SYNCED, repository.observeSyncOperations().first().single().status)

        // Trigger while online -> syncs newly persisted mutation without manual call.
        repository.updateStock(ProductId("P001"), Quantity(40))
        scheduler.notifyLocalMutation()
        runCurrent()
        scheduler.awaitIdle()
        assertEquals(40, remote.getServerSnapshot("P001")?.quantity)

        scheduler.stop()
    }
}
