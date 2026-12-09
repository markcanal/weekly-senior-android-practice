package com.practice.core.domain.auth

import com.practice.core.domain.model.ExternalAuthResult

/**
 * Pure domain/UI-boundary contract for launching an external authentication flow
 * (e.g., OAuth Chrome Custom Tab or Credential Manager).
 *
 * Implementations that require an Android Activity MUST be bound in Hilt's
 * ActivityComponent (@ActivityScoped) and never retained by @Singleton or @HiltViewModel.
 */
interface ExternalAuthLauncher {
    suspend fun launchExternalAuth(): ExternalAuthResult
}
