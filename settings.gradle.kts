rootProject.name = "twonote"
enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")

buildCache {
    local { directory = File(rootDir, ".gradle-build-cache") }
}

pluginManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google {
            mavenContent {
                includeGroupAndSubgroups("androidx")
                includeGroupAndSubgroups("com.android")
                includeGroupAndSubgroups("com.google")
            }
        }
        mavenCentral()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
include(":plugins-processor")

include(":composeApp")
include(":server")
include(":shared")

include(":plugins:ui")
include(":plugins:settings")
include(":plugins:info")
include(":plugins:io")
include(":plugins:plugin-loader")
include(":plugins:plugin-store")
include(":plugins:sync")
include(":plugins:calendar")
include(":plugins:settings_ui")
include(":plugins:editor")
include(":plugins:markdown")
include(":plugins:pen")
include(":plugins:background")

include(":icons")
include("components")
include("plugins:filetree")

if (System.getProperty("os.name").lowercase().contains("linux")) {
    includeBuild("libs/krwin-toolkit")
}