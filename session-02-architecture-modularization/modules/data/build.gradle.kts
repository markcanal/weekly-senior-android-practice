// :data/build.gradle.kts (also commonly structured as :core:data)
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
}

dependencies {
    // Depends on :core:domain to implement repository contracts.
    // `implementation` hides :core:domain transitively from anyone who only depends on :data,
    // AND prevents :data's internal dependencies (Retrofit, Room, OkHttp) from leaking.
    implementation(projects.core.domain)

    // Data-layer infrastructure is strictly encapsulated with `implementation`
    implementation(libs.retrofit)
    implementation(libs.room.runtime)
    implementation(libs.okhttp)

    // Hilt DI
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
}
