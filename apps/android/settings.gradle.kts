// Nexus Android derlemesi.
// -Pnexus.jvmOnly=true ile yalnızca saf Kotlin/JVM modülleri yüklenir
// (Android Gradle eklentisine erişimi olmayan ortamlarda çekirdek testleri koşmak için).
pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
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
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google\\.android.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
    }
}

rootProject.name = "nexus-android"

include(":core:protocol")
include(":core:transport")
include(":core:security")
include(":tools:testvectors")
project(":tools:testvectors").projectDir = file("../../tools/testvectors")
include(":tools:interop")
project(":tools:interop").projectDir = file("../../tools/interop")

val jvmOnly = providers.gradleProperty("nexus.jvmOnly").orNull == "true"
if (!jvmOnly) {
    include(":app")
}
