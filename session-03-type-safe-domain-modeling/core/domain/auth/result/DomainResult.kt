package core.domain.auth.result

/**
 * Domain-wide result wrapper modeling operations that either succeed with a value [T]
 * or fail with a domain-level [DomainError].
 *
 * Covariance `out T`:
 * Declared covariant because [DomainResult] strictly *produces* [T] and never consumes it.
 * This enables [DomainResult<Nothing>] (used in [Failure]) to be a subtype of [DomainResult<T>]
 * for any [T] without boxing, casting, or manufacturing dummy success objects.
 */
sealed interface DomainResult<out T> {

    data class Success<out T>(val data: T) : DomainResult<T>

    data class Failure(val error: DomainError) : DomainResult<Nothing>

    companion object {
        fun <T> success(data: T): DomainResult<T> = Success(data)
        fun failure(error: DomainError): DomainResult<Nothing> = Failure(error)
    }
}

/**
 * Transform the successful data value using [transform].
 */
inline fun <T, R> DomainResult<T>.map(transform: (T) -> R): DomainResult<R> = when (this) {
    is DomainResult.Success -> DomainResult.Success(transform(data))
    is DomainResult.Failure -> this
}

/**
 * FlatMap into another [DomainResult].
 */
inline fun <T, R> DomainResult<T>.flatMap(transform: (T) -> DomainResult<R>): DomainResult<R> = when (this) {
    is DomainResult.Success -> transform(data)
    is DomainResult.Failure -> this
}

/**
 * Get data or fallback value on failure.
 */
inline fun <T> DomainResult<T>.getOrElse(onFailure: (DomainError) -> T): T = when (this) {
    is DomainResult.Success -> data
    is DomainResult.Failure -> onFailure(error)
}
