// Reusable Gradle architecture enforcement script.
// Applied by root build.gradle.kts AND by Gradle TestKit negative tests (ARCH-NEG-01..04)
// so negative tests verify the exact same enforcement logic used in production builds.

tasks.register("verifyArchitectureBoundaries") {
    group = "verification"
    description = "Validates ARCH-01 (domain independence), ARCH-02 (feature isolation), and ARCH-03 (test fixture isolation) across JVM and Android (debug + release) production configurations."

    doLast {
        val violations = mutableListOf<String>()

        fun collectProductionConfigs(project: org.gradle.api.Project): List<org.gradle.api.artifacts.Configuration> {
            val isAndroid = project.plugins.hasPlugin("com.android.library") ||
                project.plugins.hasPlugin("com.android.application")
            val candidateNames = if (isAndroid) {
                listOf(
                    "debugCompileClasspath",
                    "debugRuntimeClasspath",
                    "releaseCompileClasspath",
                    "releaseRuntimeClasspath"
                )
            } else {
                listOf("compileClasspath", "runtimeClasspath")
            }
            return candidateNames.mapNotNull { name ->
                project.configurations.findByName(name)?.takeIf { it.isCanBeResolved }
            }
        }

        fun traverseDeps(
            config: org.gradle.api.artifacts.Configuration,
            onDependency: (chain: String, label: String) -> Unit
        ) {
            val root = config.incoming.resolutionResult.root
            val visited = mutableSetOf<String>()
            fun visit(
                node: org.gradle.api.artifacts.result.ResolvedComponentResult,
                path: List<String>
            ) {
                val key = node.id.displayName
                if (!visited.add(key)) return
                for (dep in node.dependencies) {
                    if (dep is org.gradle.api.artifacts.result.ResolvedDependencyResult) {
                        val selected = dep.selected
                        val label = selected.id.displayName
                        val nextPath = path + label
                        onDependency(nextPath.joinToString(" -> "), label)
                        visit(selected, nextPath)
                    }
                }
            }
            visit(root, listOf(root.id.displayName))
        }

        val testOnlyProjectPrefixes = listOf(
            "project :core:testing",
            "project :testing:"
        )
        val forbiddenDomainPlugins = listOf(
            "com.android.library",
            "com.android.application",
            "com.google.dagger.hilt.android",
            "androidx.room"
        )
        val forbiddenDomainCoords = listOf(
            "com.google.android",
            "androidx.room",
            "androidx.lifecycle",
            "com.squareup.retrofit2",
            "com.squareup.okhttp3",
            "com.google.dagger",
            "project :data:",
            "project :feature:"
        )
        val forbiddenFeatureCoords = listOf(
            "project :data:",
            "androidx.room",
            "com.squareup.retrofit2",
            "com.squareup.okhttp3"
        )

        rootProject.subprojects.forEach { proj ->
            val path = proj.path
            val isTestOnlyModule = path == ":core:testing" || path.startsWith(":testing:")

            // ARCH-01: Domain independence
            if (path == ":core:domain") {
                forbiddenDomainPlugins.forEach { pluginId ->
                    if (proj.plugins.hasPlugin(pluginId)) {
                        violations.add(
                            "[ARCH-01] Module '$path' applies prohibited plugin '$pluginId'. " +
                                "Fix: Keep ':core:domain' a pure Kotlin JVM module."
                        )
                    }
                }
                collectProductionConfigs(proj).forEach { config ->
                    traverseDeps(config) { chain, label ->
                        if (forbiddenDomainCoords.any { label.startsWith(it) || label.contains(it) }) {
                            violations.add(
                                "[ARCH-01] Module '$path' (${config.name}) has prohibited dependency '$label' via: $chain. " +
                                    "Fix: Depend only on pure Kotlin abstractions in ':core:domain'."
                            )
                        }
                    }
                }
            }

            // ARCH-02: Feature isolation (JVM or Android debug/release variants)
            if (path.startsWith(":feature:")) {
                collectProductionConfigs(proj).forEach { config ->
                    traverseDeps(config) { chain, label ->
                        if (forbiddenFeatureCoords.any { label.startsWith(it) || label.contains(it) }) {
                            violations.add(
                                "[ARCH-02] Module '$path' (${config.name}) depends on prohibited module/library '$label' via: $chain. " +
                                    "Fix: Depend on ':core:domain' contracts instead of concrete data/infrastructure modules."
                            )
                        }
                    }
                }
            }

            // ARCH-03: Test fixture isolation from production classpaths
            if (!isTestOnlyModule) {
                collectProductionConfigs(proj).forEach { config ->
                    traverseDeps(config) { chain, label ->
                        if (testOnlyProjectPrefixes.any { label == it || label.startsWith(it) }) {
                            violations.add(
                                "[ARCH-03] Production module '$path' (${config.name}) depends on test-only fixture '$label' via: $chain. " +
                                    "Fix: Move this dependency to 'testImplementation' or 'androidTestImplementation'."
                            )
                        }
                    }
                }
            }
        }

        if (violations.isNotEmpty()) {
            val report = buildString {
                appendLine("Architecture boundary verification FAILED (${violations.distinct().size} violation(s)):")
                violations.distinct().forEach { appendLine("  - $it") }
            }
            throw org.gradle.api.GradleException(report)
        }

        logger.lifecycle(
            "Architecture boundary verification PASSED across ${rootProject.subprojects.size} modules " +
                "(ARCH-01, ARCH-02, ARCH-03)."
        )
    }
}
