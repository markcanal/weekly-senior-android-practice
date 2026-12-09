// :app/build.gradle.kts
// The composition root: assembles all features, data implementations, and DI graph.
// No other module is allowed to depend on `:app`.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

dependencies {
    // Feature modules assembled by `:app`
    implementation(projects.feature.rewards)
    implementation(projects.feature.auth)
    implementation(projects.feature.profile)

    // Data module included ONLY at the composition root (`:app`) so Hilt
    // can resolve bindings for interfaces declared in `:core:domain`.
    implementation(projects.data)

    // Core modules needed by Application / MainActivity shell
    implementation(projects.core.domain)
    implementation(projects.core.navigation)

    // Hilt DI
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
}
