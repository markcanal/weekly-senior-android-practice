pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "session-06-advanced-testing"

include(":core:domain")
include(":core:testing")
include(":data:inventory")
include(":feature:inventory")
include(":testing:inventory-fixtures")
include(":testing:contract")
include(":testing:integration")
include(":testing:architecture")
