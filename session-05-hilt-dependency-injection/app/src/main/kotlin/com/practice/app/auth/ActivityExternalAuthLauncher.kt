package com.practice.app.auth

import androidx.activity.ComponentActivity
import com.practice.core.domain.auth.ExternalAuthLauncher
import com.practice.core.domain.model.ExternalAuthResult
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ActivityComponent
import dagger.hilt.android.scopes.ActivityScoped
import javax.inject.Inject

/**
 * Activity-bound external authentication launcher.
 * Scoped strictly to @ActivityScoped in ActivityComponent so it is destroyed
 * and garbage-collected together with the Activity on configuration change.
 */
@ActivityScoped
class ActivityExternalAuthLauncher @Inject constructor(
    private val activity: ComponentActivity
) : ExternalAuthLauncher {

    override suspend fun launchExternalAuth(): ExternalAuthResult {
        // In production: launch Chrome Custom Tabs / Credential Manager using `activity`.
        return ExternalAuthResult.Success(authCode = "sample-oauth-code-${activity.hashCode()}")
    }
}

@Module
@InstallIn(ActivityComponent::class)
abstract class ActivityAuthModule {

    @Binds
    @ActivityScoped
    abstract fun bindExternalAuthLauncher(
        implementation: ActivityExternalAuthLauncher
    ): ExternalAuthLauncher
}
