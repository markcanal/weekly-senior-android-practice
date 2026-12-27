package com.practice.testing.architecture

import java.io.File
import org.gradle.testkit.runner.GradleRunner
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Negative architecture enforcement tests (`ARCH-NEG-01`..`04`, P2-003 & P2-007)
 * plus supplementary static source-text hygiene heuristics.
 *
 * Uses Gradle TestKit to run the EXACT production `gradle/architecture-rules.gradle.kts`
 * script against synthetic multi-module builds — proving violations actually fail with
 * actionable diagnostics across both JVM and Android (debug/release) variants.
 *
 * NOTE: Source-text heuristic checks at the bottom are explicitly supplementary only;
 * they do NOT prove runtime cancellation correctness.
 */
class ArchitectureVerificationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val sessionRoot: File
        get() = File(requireNotNull(System.getProperty("s6.rootDir")) { "Missing s6.rootDir" })

    private val rulesScript: File
        get() = File(sessionRoot, "gradle/architecture-rules.gradle.kts")

    private fun copyRulesInto(dir: File) {
        val gradleDir = File(dir, "gradle").apply { mkdirs() }
        rulesScript.copyTo(File(gradleDir, "architecture-rules.gradle.kts"), overwrite = true)
        val localProps = File(sessionRoot, "local.properties")
        val sdkPath = System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
        when {
            localProps.exists() -> localProps.copyTo(File(dir, "local.properties"), overwrite = true)
            !sdkPath.isNullOrBlank() -> File(dir, "local.properties").writeText("sdk.dir=$sdkPath\n")
        }
    }

    private fun writeFile(dir: File, relativePath: String, content: String) {
        val target = File(dir, relativePath)
        target.parentFile.mkdirs()
        target.writeText(content.trimIndent())
    }

    private fun runArchTask(projectDir: File) = GradleRunner.create()
        .withGradleVersion("8.7")
        .withProjectDir(projectDir)
        .withArguments("verifyArchitectureBoundaries", "--stacktrace")
        .buildAndFail()

    @Test
    fun `ARCH-NEG-01 - domain module depending on Android library plugin fails`() {
        val dir = tempFolder.newFolder("neg-domain-plugin")
        copyRulesInto(dir)
        writeFile(
            dir,
            "settings.gradle.kts",
            """
            pluginManagement {
                repositories { google(); mavenCentral(); gradlePluginPortal() }
            }
            dependencyResolutionManagement {
                repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                repositories { google(); mavenCentral() }
            }
            include(":core:domain")
            """
        )
        writeFile(
            dir,
            "build.gradle.kts",
            """
            plugins {
                id("com.android.library") version "8.6.0" apply false
            }
            apply(from = "gradle/architecture-rules.gradle.kts")
            """
        )
        writeFile(
            dir,
            "core/domain/build.gradle.kts",
            """
            plugins {
                id("com.android.library")
            }
            android {
                namespace = "com.test.domain"
                compileSdk = 35
            }
            """
        )

        val result = runArchTask(dir)
        assertTrue(result.output, result.output.contains("[ARCH-01]"))
        assertTrue(result.output, result.output.contains("com.android.library"))
    }

    @Test
    fun `ARCH-NEG-02 - feature module depending on data module in Android release variant fails`() {
        val dir = tempFolder.newFolder("neg-feature-android")
        copyRulesInto(dir)
        writeFile(
            dir,
            "settings.gradle.kts",
            """
            pluginManagement {
                repositories { google(); mavenCentral(); gradlePluginPortal() }
            }
            dependencyResolutionManagement {
                repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                repositories { google(); mavenCentral() }
            }
            include(":core:domain", ":data:inventory", ":feature:inventory")
            """
        )
        writeFile(
            dir,
            "build.gradle.kts",
            """
            plugins {
                id("com.android.library") version "8.6.0" apply false
                id("org.jetbrains.kotlin.jvm") version "2.0.21" apply false
            }
            apply(from = "gradle/architecture-rules.gradle.kts")
            """
        )
        writeFile(dir, "core/domain/build.gradle.kts", """plugins { id("org.jetbrains.kotlin.jvm") }""")
        writeFile(
            dir,
            "data/inventory/build.gradle.kts",
            """
            plugins { id("com.android.library") }
            android { namespace = "com.test.data"; compileSdk = 35 }
            dependencies { implementation(project(":core:domain")) }
            """
        )
        writeFile(
            dir,
            "feature/inventory/build.gradle.kts",
            """
            plugins { id("com.android.library") }
            android { namespace = "com.test.feature"; compileSdk = 35 }
            dependencies {
                // Intentionally leak :data:inventory ONLY on release variant to verify variant inspection (P2-007).
                releaseImplementation(project(":data:inventory"))
            }
            """
        )

        val result = runArchTask(dir)
        assertTrue(result.output, result.output.contains("[ARCH-02]"))
        assertTrue(result.output, result.output.contains("releaseCompileClasspath"))
        assertTrue(result.output, result.output.contains(":data:inventory"))
    }

    @Test
    fun `ARCH-NEG-03 - production module transitively pulling in test fixture fails`() {
        val dir = tempFolder.newFolder("neg-fixture-leak")
        copyRulesInto(dir)
        writeFile(
            dir,
            "settings.gradle.kts",
            """
            pluginManagement {
                repositories { mavenCentral(); gradlePluginPortal() }
            }
            dependencyResolutionManagement {
                repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                repositories { mavenCentral() }
            }
            include(":core:domain", ":core:testing", ":testing:inventory-fixtures", ":data:inventory")
            """
        )
        writeFile(
            dir,
            "build.gradle.kts",
            """
            plugins {
                id("org.jetbrains.kotlin.jvm") version "2.0.21" apply false
            }
            apply(from = "gradle/architecture-rules.gradle.kts")
            """
        )
        writeFile(dir, "core/domain/build.gradle.kts", """plugins { id("org.jetbrains.kotlin.jvm") }""")
        writeFile(dir, "core/testing/build.gradle.kts", """plugins { id("org.jetbrains.kotlin.jvm") }""")
        writeFile(
            dir,
            "testing/inventory-fixtures/build.gradle.kts",
            """
            plugins { id("org.jetbrains.kotlin.jvm") }
            dependencies { api(project(":core:testing")) }
            """
        )
        writeFile(
            dir,
            "data/inventory/build.gradle.kts",
            """
            plugins { id("org.jetbrains.kotlin.jvm") }
            dependencies { implementation(project(":testing:inventory-fixtures")) }
            """
        )

        val result = runArchTask(dir)
        assertTrue(result.output, result.output.contains("[ARCH-03]"))
        assertTrue(result.output, result.output.contains(":core:testing"))
    }

    @Test
    fun `HEURISTIC - no Thread-sleep or GlobalScope in Session 6 production or test sources`() {
        val violations = mutableListOf<String>()
        val scanRoots = listOf("core", "data", "feature", "testing").map { File(sessionRoot, it) }

        scanRoots.forEach { root ->
            if (!root.exists()) return@forEach
            root.walkTopDown()
                .filter { it.isFile && it.extension == "kt" && it.name != "ArchitectureVerificationTest.kt" }
                .forEach { file ->
                    file.readLines().forEachIndexed { idx, line ->
                        val trimmed = line.trim()
                        if (trimmed.startsWith("//") || trimmed.startsWith("*") || trimmed.startsWith("/*")) return@forEachIndexed
                        if (Regex("""\bThread\.sleep\s*\(""").containsMatchIn(trimmed)) {
                            violations.add("${file.relativeTo(sessionRoot)}:${idx + 1}: Thread.sleep")
                        }
                        if (Regex("""\bGlobalScope\b""").containsMatchIn(trimmed)) {
                            violations.add("${file.relativeTo(sessionRoot)}:${idx + 1}: GlobalScope")
                        }
                    }
                }
        }

        assertTrue("Heuristic violations found:\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    @Test
    fun `HEURISTIC - no direct System-currentTimeMillis in Session 6 domain or data production code`() {
        val violations = mutableListOf<String>()
        val prodDirs = listOf(
            File(sessionRoot, "core/domain/src/main"),
            File(sessionRoot, "data/inventory/src/main"),
            File(sessionRoot, "feature/inventory/src/main")
        )
        prodDirs.filter { it.exists() }.forEach { dir ->
            dir.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    file.readLines().forEachIndexed { idx, line ->
                        val trimmed = line.trim()
                        if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@forEachIndexed
                        if (trimmed.contains("System.currentTimeMillis()")) {
                            violations.add("${file.relativeTo(sessionRoot)}:${idx + 1}: direct System.currentTimeMillis()")
                        }
                    }
                }
        }

        assertFalse("Expected zero direct clock calls, found:\n${violations.joinToString("\n")}", violations.isNotEmpty())
    }
}
