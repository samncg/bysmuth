pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
        // Spotify's library isn't on Maven, so it sits in the project
        exclusiveContent {
            forRepository { maven(rootDir.resolve("spotify/sdk").toURI()) }
            filter { includeModule("com.spotify.android", "app-remote") }
        }
    }
}

rootProject.name = "Bysmuth"
include(":app", ":ui-glass", ":library", ":player", ":lyrics", ":spotify")
