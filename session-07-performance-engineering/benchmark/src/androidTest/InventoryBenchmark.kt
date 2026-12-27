package com.practice.benchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Representative Macrobenchmark sample measuring the two core release gates:
 * 1. Cold startup TTID / TTFD.
 * 2. Frame timing (p50/p90/p95/p99) while flinging a 2,000-item inventory LazyColumn.
 *
 * Run against a non-debuggable, R8-minified `benchmark` build type on a physical device.
 * Baseline measurements should be compared across identical hardware and compilation modes.
 */
@RunWith(AndroidJUnit4::class)
class InventoryBenchmark {

    @get:Rule
    val benchmarkRule = MacrobenchmarkRule()

    @Test
    fun coldStartupBaseline() = benchmarkRule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(StartupTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        startupMode = StartupMode.COLD,
        iterations = 10
    ) {
        pressHome()
        startActivityAndWait()
        // Wait until meaningful dashboard content renders (TTFD marker).
        device.wait(Until.hasObject(By.res(TARGET_PACKAGE, "dashboard_ready")), 5_000)
    }

    @Test
    fun scrollInventoryList() = benchmarkRule.measureRepeated(
        packageName = TARGET_PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        compilationMode = CompilationMode.Partial(),
        startupMode = StartupMode.WARM,
        iterations = 8,
        setupBlock = {
            pressHome()
            startActivityAndWait()
            device.findObject(By.res(TARGET_PACKAGE, "nav_inventory"))?.click()
            device.wait(Until.hasObject(By.res(TARGET_PACKAGE, "inventory_list")), 5_000)
        }
    ) {
        val list = device.findObject(By.res(TARGET_PACKAGE, "inventory_list"))
        list?.setGestureMargin(device.displayWidth / 5)
        repeat(3) {
            list?.fling(Direction.DOWN)
            device.waitForIdle()
        }
    }

    companion object {
        private const val TARGET_PACKAGE = "com.practice.inventory"
    }
}
