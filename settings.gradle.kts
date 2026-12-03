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

rootProject.name = "Nagare"

include(
    ":app",
    ":core:model",
    ":core:net",
    ":core:sources",
    ":core:anilist",
    ":core:torrent",
    ":core:data",
)
