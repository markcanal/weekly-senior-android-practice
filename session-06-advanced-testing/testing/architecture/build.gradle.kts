plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation(gradleTestKit())
    testImplementation(libs.junit)
}

tasks.test {
    systemProperty("s6.rootDir", rootProject.projectDir.absolutePath)
}
