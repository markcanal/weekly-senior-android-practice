package com.practice.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

/**
 * Application composition root. Aggregates :feature:*, :data:*, and :core:network
 * so Hilt generates SingletonComponent and child components at compile time.
 */
@HiltAndroidApp
class PracticeApplication : Application()
