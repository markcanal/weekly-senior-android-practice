// :feature:rewards/build.gradle.kts
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

dependencies {
    // Depends ONLY on domain abstractions and lightweight UI/navigation contracts.
    // NEVER depends on `:data` or sibling `:feature:*` modules (like `:feature:auth`).
    implementation(projects.core.domain)
    implementation(projects.core.ui)
    implementation(projects.core.navigation)

    // Exposed via `api` ONLY if public signatures of :feature:rewards require types from it
    // (e.g., Navigation 3 / NavGraphBuilder helper types if :app wires the route directly).
    // Generally, prefer `implementation` unless an external consumer needs the type on its compile classpath.
    api(libs.androidx.navigation.compose)

    // Internal UI/presentation libraries hidden via `implementation`
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    // Hilt DI
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
}
