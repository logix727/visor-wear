pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google {
            content {
                includeGroupByRegex("androidx.*")
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "visor-wear"

include(":shared")
include(":phone")
include(":wear")

// Visor's glasses connection stack (AGPL-3.0), used by the watch to talk to the glasses directly.
// Lives in the external/visor submodule (logix727/visor); `git submodule update --init` fetches it.
if (file("external/visor/settings.gradle.kts").exists()) {
    includeBuild("external/visor") {
        dependencySubstitution {
            substitute(module("visor-core:connection")).using(project(":core:connection"))
            substitute(module("visor-core:transport")).using(project(":core:transport"))
            substitute(module("visor-core:identity")).using(project(":core:identity"))
        }
    }
}
