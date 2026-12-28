package com.practice.testing.integration

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.practice.core.domain.inventory.DomainResult
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
import com.practice.core.domain.inventory.RefreshSummary
import com.practice.core.domain.inventory.ResolutionAction
import com.practice.core.domain.inventory.ResolutionResult
import com.practice.core.domain.inventory.StockUpdateResult
import com.practice.core.domain.inventory.SyncStatus
import com.practice.core.domain.inventory.SyncSummary
import com.practice.core.domain.inventory.SyncTrigger
import com.practice.core.domain.inventory.SynchronizationGateway
import com.practice.core.testing.FakeClock
import com.practice.core.testing.FakeConnectivityMonitor
import com.practice.core.testing.FakeOperationIdGenerator
import com.practice.data.inventory.ActiveSyncOwnerRegistry
import com.practice.data.inventory.ConnectivityTriggeredSyncScheduler
import com.practice.data.inventory.InventoryDatabase
import com.practice.data.inventory.InventorySyncCoordinator
import com.practice.data.inventory.OfflineFirstInventoryRepository
import com.practice.data.inventory.PendingStockOperationEntity
import com.practice.data.inventory.RemoteProductSnapshot
import com.practice.data.inventory.RemoteStockUpdateResponse
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Deterministic regression suite for PR #1 review findings (P1-012..P1-019, P2-008..P2-010).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class SyncReviewRegressionTest {

    private lateinit var database: InventoryDatabase
    private lateinit var clock: FakeClock
    private lateinit var idGen: FakeOperationIdGenerator
    private lateinit var remote: FakeInventoryRemoteDataSource
    private lateinit var ownerRegistry: ActiveSyncOwnerRegistry
    private lateinit var repository: OfflineFirstInventoryRepository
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
    fun `REG-P1-012 - single connectivity restoration drains three offline updates in FIFO order`() = runTest {
        coordinator.refreshFromRemote()
        remote.isOffline = true

        repository.updateStock(ProductId("P001"), Quantity(90))
        repository.updateStock(ProductId("P001"), Quantity(70))
        repository.updateStock(ProductId("P001"), Quantity(55))

        val connectivity = FakeConnectivityMonitor(initialConnected = false)
        val scheduler = ConnectivityTriggeredSyncScheduler(
            connectivityMonitor = connectivity,
            syncGateway = coordinator,
            clock = clock,
            scope = backgroundScope
        )
        scheduler.start()
        runCurrent()
        assertEquals(0, remote.submittedOperationIds.size)

        remote.isOffline = false
        connectivity.setConnected(true)
        runCurrent()
        scheduler.awaitIdle()

        assertEquals(listOf("op-1", "op-2", "op-3"), remote.submittedOperationIds)
        assertEquals(55, remote.getServerSnapshot("P001")?.quantity)
        assertEquals(4L, remote.getServerSnapshot("P001")?.serverRevision)
        assertTrue(repository.observeSyncOperations().first().all { it.status == SyncStatus.SYNCED })
        scheduler.stop()
    }

    @Test
    fun `REG-P1-013 - persistent refresh ordering survives coordinator recreation and DB reopen`() = runTest {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dbFile = File(context.cacheDir, "p1_013_refresh_order.db")
        dbFile.delete()
        try {
            val db1 = Room.databaseBuilder(context, InventoryDatabase::class.java, dbFile.absolutePath)
                .allowMainThreadQueries()
                .build()
            val sharedRegistry = ActiveSyncOwnerRegistry()
            val c1 = InventorySyncCoordinator(db1, remote, clock, FakeOperationIdGenerator("c1"), "o1", sharedRegistry)
            assertEquals(2, (c1.refreshFromRemote() as DomainResult.Success).data.appliedCount)
            assertEquals(2, (c1.refreshFromRemote() as DomainResult.Success).data.fetchedCount)
            db1.close()

            // Reopen DB with brand-new coordinator; valid newer server update must NOT be rejected.
            val db2 = Room.databaseBuilder(context, InventoryDatabase::class.java, dbFile.absolutePath)
                .allowMainThreadQueries()
                .build()
            remote.setServerSnapshot(serverP1.copy(quantity = 64, serverRevision = 2L))
            val c2 = InventorySyncCoordinator(db2, remote, clock, FakeOperationIdGenerator("c2"), "o2", ActiveSyncOwnerRegistry())
            val refresh = (c2.refreshFromRemote() as DomainResult.Success).data
            assertEquals(1, refresh.appliedCount)
            assertEquals(0, refresh.skippedStaleCount)
            assertEquals(64, db2.productDao().getById("P001")?.quantity)

            // Overlapping refreshes across two independent coordinators sharing db2 still drop stale response.
            val slowGate = CompletableDeferred<Unit>()
            val fastGate = CompletableDeferred<Unit>()
            var calls = 0
            remote.customFetchHook = {
                if (++calls == 1) {
                    slowGate.await()
                    listOf(serverP1.copy(quantity = 50, serverRevision = 3L))
                } else {
                    fastGate.await()
                    listOf(serverP1.copy(quantity = 30, serverRevision = 4L))
                }
            }
            val c3 = InventorySyncCoordinator(db2, remote, clock, FakeOperationIdGenerator("c3"), "o3", ActiveSyncOwnerRegistry())
            val slow = async { c2.refreshFromRemote() }
            runCurrent()
            val fast = async { c3.refreshFromRemote() }
            runCurrent()

            fastGate.complete(Unit)
            assertEquals(1, (fast.await() as DomainResult.Success).data.appliedCount)
            slowGate.complete(Unit)
            val staleSummary = (slow.await() as DomainResult.Success).data
            assertEquals(0, staleSummary.appliedCount)
            assertEquals(1, staleSummary.skippedStaleCount)
            assertEquals(30, db2.productDao().getById("P001")?.quantity)
            db2.close()
        } finally {
            dbFile.delete()
            File("${dbFile.absolutePath}-wal").delete()
            File("${dbFile.absolutePath}-shm").delete()
        }
    }

    @Test
    fun `REG-P1-014 - scheduler recovers cleanly after unexpected gateway exception`() = runTest {
        var calls = 0
        var recordedError: Throwable? = null
        val gateway = object : SynchronizationGateway {
            override suspend fun synchronize(trigger: SyncTrigger): SyncSummary {
                calls++
                if (calls == 1) throw IllegalStateException("Simulated SQLite corruption")
                return SyncSummary(trigger = trigger, syncedCount = 1)
            }
            override suspend fun refreshFromRemote(): DomainResult<RefreshSummary> =
                DomainResult.Success(RefreshSummary(0, 0, 0, 0))
            override suspend fun resolveOperation(operationId: String, action: ResolutionAction): ResolutionResult =
                ResolutionResult.NotFound(operationId)
        }

        val connectivity = FakeConnectivityMonitor(initialConnected = true)
        val scheduler = ConnectivityTriggeredSyncScheduler(
            connectivityMonitor = connectivity,
            syncGateway = gateway,
            clock = clock,
            scope = backgroundScope,
            onSyncError = { recordedError = it }
        )
        scheduler.start()
        runCurrent()
        scheduler.awaitIdle()

        assertEquals(1, calls)
        assertNotNull(recordedError)
        assertTrue(recordedError is IllegalStateException)

        // Subsequent trigger must NOT remain wedged.
        scheduler.notifyLocalMutation()
        runCurrent()
        scheduler.awaitIdle()
        assertEquals(2, calls)
        scheduler.stop()
    }

    @Test
    fun `REG-P1-015 - recovery preserves active operation owned by sibling coordinator sharing registry`() = runTest {
        coordinator.refreshFromRemote()
        repository.updateStock(ProductId("P001"), Quantity(77))

        val gate = CompletableDeferred<Unit>()
        remote.submitGate = gate
        val activeSync = async { coordinator.synchronize(SyncTrigger.MANUAL) }
        runCurrent()

        val recoverCoordinator = InventorySyncCoordinator(
            database = database,
            remote = remote,
            clock = clock,
            idGenerator = FakeOperationIdGenerator("rec"),
            ownerInstanceId = "owner-B",
            ownerRegistry = ownerRegistry
        )
        assertEquals(0, recoverCoordinator.recoverInterruptedOperations())
        assertEquals(SyncStatus.IN_PROGRESS, repository.observeSyncOperations().first().single().status)

        gate.complete(Unit)
        assertEquals(1, activeSync.await().syncedCount)
    }

    @Test
    fun `REG-P1-016 - cancellation after remote acceptance releases claim while preserving operationId`() = runTest {
        coordinator.refreshFromRemote()
        val op = repository.updateStock(ProductId("P001"), Quantity(48)) as StockUpdateResult.AcceptedLocally

        // Simulate cancellation right after remote commit but before local ACK persists by cancelling
        // via a non-cancellable hook after submit succeeds on server.
        remote.customFetchHook = null
        val submitDone = CompletableDeferred<Unit>()
        val cancelGate = CompletableDeferred<Unit>()
        val cancellingRemote = object : com.practice.data.inventory.RemoteInventoryDataSource {
            override suspend fun fetchProducts() = remote.fetchProducts()
            override suspend fun submitStockUpdate(operation: com.practice.core.domain.inventory.PendingStockOperation): RemoteStockUpdateResponse {
                val ack = remote.submitStockUpdate(operation)
                submitDone.complete(Unit)
                cancelGate.await() // Cancelled here AFTER remote accepted, BEFORE local ACK commits.
                return ack
            }
        }
        val cancellingCoordinator = InventorySyncCoordinator(
            database = database,
            remote = cancellingRemote,
            clock = clock,
            idGenerator = idGen,
            ownerInstanceId = "owner-cancel",
            ownerRegistry = ownerRegistry
        )

        val job = async { cancellingCoordinator.synchronize(SyncTrigger.MANUAL) }
        submitDone.await()
        assertTrue(remote.wasApplied(op.operationId))

        job.cancel(CancellationException("Killed before ACK persisted"))
        var caughtCancel = false
        try {
            job.await()
        } catch (_: CancellationException) {
            caughtCancel = true
        }
        assertTrue(caughtCancel)

        val afterCancel = repository.observeSyncOperations().first().single()
        assertEquals(SyncStatus.FAILED_RETRYABLE, afterCancel.status)
        assertEquals(op.operationId, afterCancel.operationId)
        assertNull(afterCancel.claimToken)

        // Retry with same operationId succeeds via server idempotency deduplication (no double mutation).
        val retrySummary = coordinator.synchronize(SyncTrigger.RETRY_BACKOFF_ELAPSED)
        assertEquals(1, retrySummary.syncedCount)
        assertEquals(1, remote.appliedMutationCountByProduct["P001"])
    }

    @Test
    fun `REG-P1-017 - DiscardLocalIntent marks DISCARDED and flags requiresRefresh when server state unknown`() = runTest {
        coordinator.refreshFromRemote()
        val op = repository.updateStock(ProductId("P001"), Quantity(999)) as StockUpdateResult.AcceptedLocally

        remote.nextSubmitResponse = RemoteStockUpdateResponse.PermanentFailure(422, "Invalid qty")
        coordinator.synchronize(SyncTrigger.MANUAL)

        val res = coordinator.resolveOperation(op.operationId, ResolutionAction.DiscardLocalIntent)
        assertTrue(res is ResolutionResult.Resolved)
        val resolved = res as ResolutionResult.Resolved
        assertTrue(resolved.requiresRefresh)

        val opAfter = repository.observeSyncOperations().first().single()
        assertEquals(SyncStatus.DISCARDED, opAfter.status)
        assertFalse(opAfter.isUnresolved)

        // Because the op is now DISCARDED (not unresolved), refreshFromRemote reconciles quantity safely.
        coordinator.refreshFromRemote()
        val product = (repository.getProducts() as DomainResult.Success).data.first { it.id == ProductId("P001") }
        assertEquals(Quantity(100), product.quantity)
    }

    @Test
    fun `REG-P1-018 - optimistic concurrency conflict generated on revision mismatch and resolved on retry`() = runTest {
        coordinator.refreshFromRemote()
        val op = repository.updateStock(ProductId("P001"), Quantity(60)) as StockUpdateResult.AcceptedLocally

        // Simulate concurrent remote update moving server revision from 1 -> 5.
        remote.setServerSnapshot(serverP1.copy(quantity = 88, serverRevision = 5L))

        val summary = coordinator.synchronize(SyncTrigger.MANUAL)
        assertEquals(1, summary.conflictCount)
        val conflicted = repository.observeSyncOperations().first().single()
        assertEquals(SyncStatus.CONFLICT, conflicted.status)

        // RetryWithCorrectedQuantity updates base_server_revision to 5L and succeeds cleanly.
        val resolved = coordinator.resolveOperation(
            op.operationId,
            ResolutionAction.RetryWithCorrectedQuantity(Quantity(72))
        ) as ResolutionResult.Resolved
        assertEquals(5L, repository.observeSyncOperations().first().single().baseServerRevision)

        val retrySummary = coordinator.synchronize(SyncTrigger.MANUAL)
        assertEquals(1, retrySummary.syncedCount)
        assertEquals(72, remote.getServerSnapshot("P001")?.quantity)
        assertEquals(6L, remote.getServerSnapshot("P001")?.serverRevision)
        assertEquals(resolved.operationId, remote.submittedOperationIds.last())
    }

    @Test
    fun `REG-P1-019 - earliest retry deadline ignores blocked queues and expired followers`() = runTest {
        coordinator.refreshFromRemote()
        repository.updateStock(ProductId("P001"), Quantity(999))
        repository.updateStock(ProductId("P001"), Quantity(50))

        // Block op-1 permanently; manually mark op-2 FAILED_RETRYABLE with expired timestamp.
        remote.nextSubmitResponse = RemoteStockUpdateResponse.PermanentFailure(422, "Bad qty")
        coordinator.synchronize(SyncTrigger.MANUAL)

        val op2 = repository.observeSyncOperations().first()[1]
        database.pendingOperationDao().tryClaimOperation(op2.operationId, "noop", "noop", clock.nowEpochMs())
        // Force an expired FAILED_RETRYABLE follower behind the blocked head directly in DB.
        database.openHelper.writableDatabase.execSQL(
            "UPDATE pending_stock_operations SET status='FAILED_RETRYABLE', next_retry_at_epoch_ms=${clock.nowEpochMs() - 5_000L}, claim_token=NULL WHERE operation_id='${op2.operationId}'"
        )

        val summary = coordinator.synchronize(SyncTrigger.MANUAL)
        assertEquals(1, summary.blockedCount)
        assertEquals(0, summary.claimedCount)
        assertNull(summary.earliestNextRetryAtEpochMs)
    }

    @Test
    fun `REG-P2-008 - post-commit notification failure does not fail committed local mutation`() = runTest {
        coordinator.refreshFromRemote()
        var callbackError: Throwable? = null
        val repoWithFailingHook = OfflineFirstInventoryRepository(
            database = database,
            clock = clock,
            idGenerator = idGen,
            onLocalMutationCommitted = { throw RuntimeException("Scheduler crashed") },
            onNotificationError = { callbackError = it }
        )

        val result = repoWithFailingHook.updateStock(ProductId("P001"), Quantity(33))
        assertTrue(result is StockUpdateResult.AcceptedLocally)
        assertNotNull(callbackError)
        assertEquals(Quantity(33), (repoWithFailingHook.getProducts() as DomainResult.Success).data.first { it.id == ProductId("P001") }.quantity)
        assertEquals(1, repoWithFailingHook.observeSyncOperations().first().size)
    }

    @Test
    fun `REG-P2-009 - scheduler manual sync works while stopped and stop isolates generation`() = runTest {
        var calls = 0
        val gateway = object : SynchronizationGateway {
            override suspend fun synchronize(trigger: SyncTrigger): SyncSummary {
                calls++
                return SyncSummary(trigger = trigger)
            }
            override suspend fun refreshFromRemote(): DomainResult<RefreshSummary> =
                DomainResult.Success(RefreshSummary(0, 0, 0, 0))
            override suspend fun resolveOperation(operationId: String, action: ResolutionAction): ResolutionResult =
                ResolutionResult.NotFound(operationId)
        }
        val connectivity = FakeConnectivityMonitor(initialConnected = true)
        val scheduler = ConnectivityTriggeredSyncScheduler(connectivity, gateway, clock, backgroundScope)

        // Manual sync is explicitly permitted while stopped as a one-shot run.
        scheduler.triggerManualSync()
        runCurrent()
        scheduler.awaitIdle()
        assertEquals(1, calls)

        // Start -> stop -> restart works cleanly.
        scheduler.start()
        runCurrent()
        scheduler.awaitIdle()
        assertEquals(2, calls)

        scheduler.stop()
        scheduler.notifyLocalMutation() // ignored while stopped
        runCurrent()
        assertEquals(2, calls)

        scheduler.start()
        runCurrent()
        scheduler.awaitIdle()
        assertEquals(3, calls)
        scheduler.stop()
    }

    @Test
    fun `REG-P2-010 - out-of-order stale refresh does not insert previously unknown product`() = runTest {
        coordinator.refreshFromRemote()
        val slowGate = CompletableDeferred<Unit>()
        val fastGate = CompletableDeferred<Unit>()
        var calls = 0
        remote.customFetchHook = {
            if (++calls == 1) {
                slowGate.await()
                listOf(
                    serverP1.copy(quantity = 75, serverRevision = 2L),
                    RemoteProductSnapshot("P999", "Ghost Item", 10, 2, 1_700_000_000_000L, 1L)
                )
            } else {
                fastGate.await()
                listOf(serverP1.copy(quantity = 50, serverRevision = 3L))
            }
        }

        val slow = async { coordinator.refreshFromRemote() }
        runCurrent()
        val fast = async { coordinator.refreshFromRemote() }
        runCurrent()

        fastGate.complete(Unit)
        assertEquals(1, (fast.await() as DomainResult.Success).data.appliedCount)

        slowGate.complete(Unit)
        val staleSummary = (slow.await() as DomainResult.Success).data
        assertEquals(0, staleSummary.appliedCount)
        assertEquals(2, staleSummary.skippedStaleCount)
        assertNull(database.productDao().getById("P999"))
    }
}
