plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(project(":core:domain"))
    api(project(":core:testing"))
    api(libs.junit)
    api(libs.kotlinx.coroutines.test)
}
