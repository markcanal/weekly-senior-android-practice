package com.practice.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.practice.core.domain.auth.ExternalAuthLauncher
import com.practice.feature.auth.AuthEffect
import com.practice.feature.auth.AuthViewModel
import com.practice.feature.product.ProductViewModel
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

/**
 * Activity composition entry point.
 * - ProductViewModel and AuthViewModel live in ViewModelComponent (outlive rotation).
 * - ExternalAuthLauncher lives in ActivityComponent (recreated per Activity instance).
 * - ViewModels emit one-shot AuthEffect events rather than holding Activity references.
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var externalAuthLauncher: ExternalAuthLauncher

    private val authViewModel: AuthViewModel by viewModels()
    private val productViewModel: ProductViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                authViewModel.effects.collect { effect ->
                    when (effect) {
                        AuthEffect.RequestExternalSignIn -> {
                            val result = externalAuthLauncher.launchExternalAuth()
                            authViewModel.onExternalAuthResult(result)
                        }
                    }
                }
            }
        }
    }
}
