import gobley.gradle.GobleyHost
import gobley.gradle.Variant
import gobley.gradle.cargo.dsl.*

plugins {
    kotlin("multiplatform") version "2.3.20"
    id("dev.gobley.cargo") version "0.3.7"
    id("dev.gobley.uniffi") version "0.3.7"
    kotlin("plugin.atomicfu") version "2.3.20"
}

group = "io.github.okhsunrog"
version = "0.1.0"

kotlin {
    jvm()
}

val isReleaseTask = gradle.startParameter.taskNames.any { it.contains("Release") }
val rustVariant = if (
    isReleaseTask ||
    providers.gradleProperty("krwin.release").map(String::toBoolean).getOrElse(false)
) {
    Variant.Release
} else {
    Variant.Debug
}

cargo {
    packageDirectory = layout.projectDirectory.dir("src/commonMain/rust")

    builds.jvm {
        embedRustLibrary = (rustTarget == GobleyHost.current.rustTarget)
        jvmVariant = rustVariant
    }

    if (System.getenv("DEVENV_PROFILE") != null) {
        installTargetBeforeBuild.set(false)
    }
}

uniffi {
    generateFromLibrary {
        build = GobleyHost.current.rustTarget
        variant = rustVariant
    }
}

if (System.getenv("DEVENV_PROFILE") != null) {
    tasks.matching { it.name.startsWith("rustUpTargetAdd") }.configureEach {
        enabled = false
    }
}
