package com.practice.core.analytics

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * Leak-free replacement for a singleton retaining an Activity reference.
 *
 * Anti-pattern eliminated:
 *   object ScreenManager { private var currentActivity: Activity? = null }
 *
 * Instead:
 * - Track only lightweight immutable screen identifiers (String class names), NEVER Activity instances.
 * - Register callbacks on the Application lifecycle, matching the singleton's lifetime.
 * - Provide explicit unregister support for tests and teardown hygiene.
 */
class LifecycleSafeAnalyticsTracker(
    private val onScreenViewed: (screenName: String) -> Unit
) {
    private var currentScreenName: String? = null
    private var registeredCallbacks: Application.ActivityLifecycleCallbacks? = null

    fun attach(application: Application) {
        if (registeredCallbacks != null) return

        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                val screenName = activity::class.java.simpleName
                currentScreenName = screenName
                onScreenViewed(screenName)
            }

            override fun onActivityPaused(activity: Activity) {
                if (currentScreenName == activity::class.java.simpleName) {
                    currentScreenName = null
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        }

        registeredCallbacks = callbacks
        application.registerActivityLifecycleCallbacks(callbacks)
    }

    fun detach(application: Application) {
        registeredCallbacks?.let { callbacks ->
            application.unregisterActivityLifecycleCallbacks(callbacks)
        }
        registeredCallbacks = null
        currentScreenName = null
    }

    fun currentScreen(): String? = currentScreenName
}
