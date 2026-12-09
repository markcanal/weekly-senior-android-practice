// :core:domain/build.gradle.kts
// Pure Kotlin JVM module — NO Android SDK or Hilt Android plugins required.
// Maximizes incremental compilation speed and keeps business rules platform-agnostic.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    // Only lightweight, stable abstractions (coroutines, javax.inject) are exposed or used
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.javax.inject)
}
