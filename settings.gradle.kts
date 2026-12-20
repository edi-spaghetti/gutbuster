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
rootProject.name = "Gutbuster"
include(":app")
// Shared in-app updater (android-common next to this repo).
include(":updater")
project(":updater").projectDir = file("../android-common/updater")
