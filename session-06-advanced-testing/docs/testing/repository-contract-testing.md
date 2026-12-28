# Repository Contract Testing Guide

## 1. Original Exercise Contract vs Refined Contract

The original Session 6 brief proposed:

```kotlin
interface InventoryRepository {
    suspend fun getProducts(): Result<List<Product>>
    suspend fun updateStock(
        productId: ProductId,
        quantity: Quantity
    ): Result<Unit>
    fun observeLowStockProducts(): Flow<List<Product>>
}
```

### Limitations of `Result<Unit>`

`Result<Unit>` collapses materially different outcomes into one boolean success/failure:
1. Locally persisted update vs server-confirmed update.
2. Pending synchronization vs actively syncing vs failed retryable.
3. Permanent rejection (HTTP 422) vs version conflict (HTTP 409).
4. Unknown product vs SQLite transaction failure.

### Refined Session 6 Contract (Consistent with Session 3)

- `updateStock(productId: ProductId, quantity: Quantity): StockUpdateResult`
  - `AcceptedLocally(operationId: String, sequenceNumber: Long)` — committed atomically to local DB; sync is tracked separately.
  - `Rejected(reason: StockUpdateError)` — `ProductNotFound(productId)` or `PersistenceFailed(message, cause)`.
- `getProducts(): DomainResult<List<Product>>` and `searchProducts(query: String): DomainResult<List<Product>>`.
- `observeProducts()`, `observeLowStockProducts()`, `observeSyncOperations()`, and `observeBlockedQueueStatus()` expose committed local state and async sync status separately.

## 2. Invalid Quantity Boundary (`P1-005`, `P2-006`)

Because `Quantity` enforces `require(value >= 0)` in its constructor, constructing an invalid `Quantity` to test `InventoryRepository.updateStock` is impossible without breaking domain invariants. Therefore:

- **`CT-05b` (Domain unit test):** `Quantity(-1)` throws `IllegalArgumentException`; `Quantity.createOrNull(-5)` returns `null` (`DomainValidationTest`).
- **`CT-05` (Raw-input validator + ViewModel test):** `validateQuantityInput(-3)` returns `QuantityValidationResult.Invalid(RawQuantityError.Negative(-3))`; `InventoryViewModel.onUpdateStock(id, -4)` emits an error **without invoking `repository.updateStock`** (`VM-04`).
- **Repository contract tests** assume callers pass already-validated `Quantity` instances and focus on persistence/boundary guarantees.

## 3. Shared Contract Test Scenarios (`:testing:contract`)

Executed identically by `FakeInventoryRepositoryContractTest` and `RoomInventoryRepositoryContractTest`:

| ID | Scenario | Expected Guarantee |
| :--- | :--- | :--- |
| `CT-01` | Retrieve existing products | Valid domain models returned |
| `CT-02` | Empty inventory | Empty list returned |
| `CT-03` | Update known product | Committed state reflects update immediately |
| `CT-04` | Update unknown product | `Rejected(ProductNotFound)` without mutating records |
| `CT-06` | Quantity `<= threshold` | Product emitted by `observeLowStockProducts()` |
| `CT-07` | Quantity raised `> threshold` | Product removed from `observeLowStockProducts()` |
| `CT-08` | Offline update | `AcceptedLocally` returned **only after** `PENDING` op exists |
| `CT-09` | Local write failure | `Rejected(PersistenceFailed)` with zero mutation & zero orphaned op |
| `CT-10` | Search consistency | `normalizeSearchQuery` matches identically for same local dataset |
| `CT-11` | Coroutine cancellation | `CancellationException` propagates cleanly |
| `CT-12` | Fixture isolation | Earlier test mutations never leak into subsequent tests |

## 4. Guaranteed Behavioral Limitations

- In-memory `FakeInventoryRepository` passes the same behavioral contract, **but does not prove SQLite durability, foreign keys, transactions, or migrations**. Those guarantees require `RoomInventoryRepositoryContractTest` and `:testing:integration`.
- End-to-end duplicate-mutation prevention depends on the remote server implementing an idempotency ledger keyed by `operationId` (simulated in `FakeInventoryRemoteDataSource`).
