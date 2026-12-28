package com.practice.testing.integration

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.practice.core.domain.inventory.DomainResult
import com.practice.core.domain.inventory.ProductId
import com.practice.core.domain.inventory.Quantity
import com.practice.core.domain.inventory.StockUpdateError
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
import com.practice.data.inventory.ProductEntity
import com.practice.data.inventory.RemoteProductSnapshot
import com.practice.data.inventory.RemoteStockUpdateResponse
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Integration tests IT-01 through IT-15 running against a real Room SQLite database
 * (in-memory for query/transaction tests, file-backed close/reopen for IT-12 durability)
 * paired with [FakeInventoryRemoteDataSource] (simulated server contract).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class OfflineSyncIntegrationTest {

    private lateinit var database: InventoryDatabase
    private lateinit var clock: FakeClock
    private lateinit var idGen: FakeOperationIdGenerator
    private lateinit var remote: FakeInventoryRemoteDataSource
    private lateinit var repository: OfflineFirstInventoryRepository
    private lateinit var coordinator: InventorySyncCoordinator

    private val serverP1 = RemoteProductSnapshot(
        id = "P001",
        name = "USB-C Dock",
        quantity = 100,
        lowStockThreshold = 10,
        updatedAtEpochMs = 1_700_000_000_000L,
        serverRevision = 1L
    )
    private val serverP2 = RemoteProductSnapshot(
        id = "P002",
        name = "Barcode Scanner",
        quantity = 25,
        lowStockThreshold = 5,
        updatedAtEpochMs = 1_700_000_000_000L,
        serverRevision = 1L
    )

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            InventoryDatabase::class.java
        ).allowMainThreadQueries().build()
        clock = FakeClock()
        idGen = FakeOperationIdGenerator("op")
        remote = FakeInventoryRemoteDataSource(listOf(serverP1, serverP2))
        repository = OfflineFirstInventoryRepository(database, clock, idGen)
        coordinator = InventorySyncCoordinator(
            database = database,
            remote = remote,
            clock = clock,
            idGenerator = idGen,
            ownerInstanceId = "owner-1",
            ownerRegistry = ActiveSyncOwnerRegistry()
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `IT-01 - remote inventory retrieval updates local Room persistence`() = runTest {
        val refresh = coordinator.refreshFromRemote()
        assertTrue(refresh is DomainResult.Success)
        val summary = (refresh as DomainResult.Success).data
        assertEquals(2, summary.appliedCount)

        val local = (repository.getProducts() as DomainResult.Success).data
        assertEquals(2, local.size)
        assertEquals(Quantity(100), local.first { it.id == ProductId("P001") }.quantity)
        assertEquals(1L, local.first { it.id == ProductId("P001") }.serverRevision)
    }

    @Test
    fun `IT-02 - cached inventory remains available when remote is offline`() = runTest {
        coordinator.refreshFromRemote()
        remote.isOffline = true

        val refreshFailure = coordinator.refreshFromRemote()
        assertTrue(refreshFailure is DomainResult.Failure)

        val cached = (repository.getProducts() as DomainResult.Success).data
        assertEquals(2, cached.size)
        assertEquals(Quantity(100), cached.first { it.id == ProductId("P001") }.quantity)
    }

    @Test
    fun `IT-03 - offline stock update creates durable PENDING operation`() = runTest {
        coordinator.refreshFromRemote()
        remote.isOffline = true

        val update = repository.updateStock(ProductId("P001"), Quantity(80))
        assertTrue(update is StockUpdateResult.AcceptedLocally)

        val ops = repository.observeSyncOperations().first()
        assertEquals(1, ops.size)
        assertEquals(SyncStatus.PENDING, ops.single().status)
        assertEquals(Quantity(80), ops.single().requestedQuantity)
    }

    @Test
    fun `IT-04 - product update and pending operation commit atomically`() = runTest {
        coordinator.refreshFromRemote()

        val result = repository.updateStock(ProductId("P001"), Quantity(55)) as StockUpdateResult.AcceptedLocally
        val product = (repository.getProducts() as DomainResult.Success).data.first { it.id == ProductId("P001") }
        val op = repository.observeSyncOperations().first().single()

        assertEquals(Quantity(55), product.quantity)
        assertEquals(result.operationId, op.operationId)
        assertEquals(result.sequenceNumber, op.sequenceNumber)
    }

    @Test
    fun `IT-05 - mid-transaction failure rolls back BOTH product quantity and pending operation`() = runTest {
        coordinator.refreshFromRemote()
        val failingRepo = OfflineFirstInventoryRepository(
            database = database,
            clock = clock,
            idGenerator = idGen,
            afterProductUpdateHook = { throw IllegalStateException("Injected SQLite failure") }
        )

        val result = failingRepo.updateStock(ProductId("P001"), Quantity(1))
        assertTrue(result is StockUpdateResult.Rejected)
        assertTrue((result as StockUpdateResult.Rejected).reason is StockUpdateError.PersistenceFailed)

        val product = (repository.getProducts() as DomainResult.Success).data.first { it.id == ProductId("P001") }
        assertEquals(Quantity(100), product.quantity)
        assertTrue(repository.observeSyncOperations().first().isEmpty())
    }

    @Test
    fun `IT-06 - connectivity restoration triggers automatic sync without manual action`() = runTest {
        coordinator.refreshFromRemote()
        remote.isOffline = true
        repository.updateStock(ProductId("P001"), Quantity(70))

        val connectivity = FakeConnectivityMonitor(initialConnected = false)
        val scheduler = ConnectivityTriggeredSyncScheduler(
            connectivityMonitor = connectivity,
            syncGateway = coordinator,
            clock = clock,
            scope = backgroundScope
        )
        scheduler.start()
        runCurrent()

        // No sync while offline.
        assertEquals(0, remote.submittedOperationIds.size)

        // Restore connectivity -> automatic sync triggers.
        remote.isOffline = false
        connectivity.setConnected(true)
        runCurrent()
        scheduler.awaitIdle()

        assertEquals(1, remote.submittedOperationIds.size)
        assertEquals(SyncStatus.SYNCED, repository.observeSyncOperations().first().single().status)
        assertEquals(70, remote.getServerSnapshot("P001")?.quantity)
        scheduler.stop()
    }

    @Test
    fun `IT-07 - server acknowledgement updates operation status to SYNCED`() = runTest {
        coordinator.refreshFromRemote()
        repository.updateStock(ProductId("P001"), Quantity(90))

        val summary = coordinator.synchronize(SyncTrigger.MANUAL)
        assertEquals(1, summary.syncedCount)
        assertEquals(SyncStatus.SYNCED, repository.observeSyncOperations().first().single().status)
        assertEquals(2L, (repository.getProducts() as DomainResult.Success).data.first { it.id == ProductId("P001") }.serverRevision)
    }

    @Test
    fun `IT-08 - temporary network failure marks FAILED_RETRYABLE and retains pending work`() = runTest {
        coordinator.refreshFromRemote()
        remote.isOffline = true
        repository.updateStock(ProductId("P001"), Quantity(65))

        val summary = coordinator.synchronize(SyncTrigger.MANUAL)
        assertEquals(1, summary.retryableFailureCount)
        val op = repository.observeSyncOperations().first().single()
        assertEquals(SyncStatus.FAILED_RETRYABLE, op.status)
        assertTrue(op.nextRetryAtEpochMs > clock.nowEpochMs())
    }

    @Test
    fun `IT-09 - permanent 4xx marks FAILED_PERMANENT and 409 marks CONFLICT`() = runTest {
        coordinator.refreshFromRemote()
        repository.updateStock(ProductId("P001"), Quantity(40))
        repository.updateStock(ProductId("P002"), Quantity(10))

        remote.nextSubmitResponse = RemoteStockUpdateResponse.PermanentFailure(422, "Invalid SKU state")
        val firstPass = coordinator.synchronize(SyncTrigger.MANUAL)
        assertEquals(1, firstPass.permanentFailureCount)

        // Second op for P002 succeeded in first pass; queue a new one to test CONFLICT.
        repository.updateStock(ProductId("P002"), Quantity(8))
        remote.nextSubmitResponse = RemoteStockUpdateResponse.Conflict(
            code = 409,
            serverQuantity = 19,
            serverRevision = 5L,
            message = "Version mismatch"
        )
        val secondPass = coordinator.synchronize(SyncTrigger.MANUAL)
        assertEquals(1, secondPass.conflictCount)
        assertEquals(1, secondPass.blockedCount)

        val blocked = repository.observeBlockedQueueStatus().first()
        assertEquals(setOf(ProductId("P001"), ProductId("P002")), blocked.blockedProductIds)
    }

    @Test
    fun `IT-10 - retries reuse identical persisted operationId`() = runTest {
        coordinator.refreshFromRemote()
        val accepted = repository.updateStock(ProductId("P001"), Quantity(88)) as StockUpdateResult.AcceptedLocally

        remote.isOffline = true
        coordinator.synchronize(SyncTrigger.MANUAL)

        remote.isOffline = false
        clock.advanceBy(5_000L)
        coordinator.synchronize(SyncTrigger.RETRY_BACKOFF_ELAPSED)

        assertEquals(listOf(accepted.operationId, accepted.operationId), remote.submittedOperationIds)
    }

    @Test
    fun `IT-11 - lost ACK after server commit retries safely without double mutation`() = runTest {
        coordinator.refreshFromRemote()
        val accepted = repository.updateStock(ProductId("P001"), Quantity(77)) as StockUpdateResult.AcceptedLocally

        // Server applies the mutation, then drops connection before sending ACK.
        remote.loseNextAckAfterCommit = true
        val firstAttempt = coordinator.synchronize(SyncTrigger.MANUAL)
        assertEquals(1, firstAttempt.retryableFailureCount)
        assertTrue(remote.wasApplied(accepted.operationId))
        assertEquals(1, remote.appliedMutationCountByProduct["P001"])

        // Retry with SAME operationId -> simulated server recognizes duplicate & returns ACK.
        clock.advanceBy(5_000L)
        val retryAttempt = coordinator.synchronize(SyncTrigger.RETRY_BACKOFF_ELAPSED)
        assertEquals(1, retryAttempt.syncedCount)
        assertEquals(1, remote.appliedMutationCountByProduct["P001"])
        assertEquals(77, remote.getServerSnapshot("P001")?.quantity)
        assertEquals(SyncStatus.SYNCED, repository.observeSyncOperations().first().single().status)
    }

    @Test
    fun `IT-12 - file-backed database close and reopen preserves pending ops and recovers abandoned IN_PROGRESS`() = runTest {
        val dbFile = File.createTempFile("inventory-durability-", ".db")
        try {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()

            // First database session: seed product, accept offline mutation, simulate abandoned IN_PROGRESS row.
            val db1 = Room.databaseBuilder(context, InventoryDatabase::class.java, dbFile.absolutePath)
                .allowMainThreadQueries()
                .build()
            db1.productDao().upsert(ProductEntity.fromDomain(serverP1.toEntity(0L).toDomain()))
            val repo1 = OfflineFirstInventoryRepository(db1, clock, idGen)
            val op = repo1.updateStock(ProductId("P001"), Quantity(42)) as StockUpdateResult.AcceptedLocally
            db1.pendingOperationDao().tryClaimOperation(
                operationId = op.operationId,
                claimToken = "stale-token",
                ownerInstanceId = "crashed-owner",
                nowEpochMs = clock.nowEpochMs()
            )
            db1.close()

            // Second database session (storage durability check — NOT Android OS process-death proof).
            val db2 = Room.databaseBuilder(context, InventoryDatabase::class.java, dbFile.absolutePath)
                .allowMainThreadQueries()
                .build()
            val coordinator2 = InventorySyncCoordinator(
                database = db2,
                remote = remote,
                clock = clock,
                idGenerator = FakeOperationIdGenerator("recover"),
                ownerInstanceId = "new-owner",
                ownerRegistry = ActiveSyncOwnerRegistry()
            )
            val recoveredCount = coordinator2.recoverInterruptedOperations()
            assertEquals(1, recoveredCount)

            val repo2 = OfflineFirstInventoryRepository(db2, clock, FakeOperationIdGenerator("r2"))
            val opAfterReopen = repo2.observeSyncOperations().first().single()
            assertEquals(SyncStatus.PENDING, opAfterReopen.status)
            assertEquals(Quantity(42), opAfterReopen.requestedQuantity)

            // Sync completes cleanly after recovery.
            val summary = coordinator2.synchronize(SyncTrigger.STARTUP_ONLINE)
            assertEquals(1, summary.syncedCount)
            assertEquals(42, remote.getServerSnapshot("P001")?.quantity)
            db2.close()
        } finally {
            dbFile.delete()
            File("${dbFile.absolutePath}-wal").delete()
            File("${dbFile.absolutePath}-shm").delete()
        }
    }

    @Test
    fun `IT-13 - multiple updates to same product sync in strict FIFO sequence order`() = runTest {
        coordinator.refreshFromRemote()
        repository.updateStock(ProductId("P001"), Quantity(90))
        repository.updateStock(ProductId("P001"), Quantity(75))
        repository.updateStock(ProductId("P001"), Quantity(60))

        // P1-012: Single synchronization pass drains all 3 eligible operations in FIFO order.
        val summary = coordinator.synchronize(SyncTrigger.LOCAL_MUTATION)
        assertEquals(3, summary.syncedCount)

        assertEquals(listOf("op-1", "op-2", "op-3"), remote.submittedOperationIds)
        assertEquals(60, remote.getServerSnapshot("P001")?.quantity)
        val local = (repository.getProducts() as DomainResult.Success).data.first { it.id == ProductId("P001") }
        assertEquals(Quantity(60), local.quantity)
    }

    @Test
    fun `IT-14 - stale remote refresh does not overwrite product with PENDING operation`() = runTest {
        coordinator.refreshFromRemote()
        repository.updateStock(ProductId("P001"), Quantity(80))

        // Server still reports stale quantity 100.
        remote.setServerSnapshot(serverP1.copy(quantity = 100, serverRevision = 1L))
        val refresh = (coordinator.refreshFromRemote() as DomainResult.Success).data
        assertEquals(1, refresh.skippedUnresolvedCount)

        val local = (repository.getProducts() as DomainResult.Success).data.first { it.id == ProductId("P001") }
        assertEquals(Quantity(80), local.quantity)
    }

    @Test
    fun `IT-15 - search results remain consistent across online and offline states for identical local dataset`() = runTest {
        coordinator.refreshFromRemote()
        val onlineSearch = (repository.searchProducts("  barcode   SCANNER ") as DomainResult.Success).data

        remote.isOffline = true
        val offlineSearch = (repository.searchProducts("barcode scanner") as DomainResult.Success).data

        assertEquals(onlineSearch.map { it.id }, offlineSearch.map { it.id })
        assertEquals(listOf(ProductId("P002")), offlineSearch.map { it.id })
    }
}
