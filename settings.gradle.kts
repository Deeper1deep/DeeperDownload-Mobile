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
        // NewPipe Extractor (YouTube) is published on JitPack, not Maven Central.
        // Declared here, in settings, so FAIL_ON_PROJECT_REPOS still holds:
        // no module adds its own repositories.
        maven { url = uri("https://jitpack.io") }
    }
}

rootProject.name = "DeeperDownload"
include(":app")
