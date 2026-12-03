import gobley.gradle.GobleyHost
import gobley.gradle.cargo.dsl.android
import gobley.gradle.cargo.dsl.jvm
import gobley.gradle.rust.dsl.RustExtension
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.dokka)
    alias(libs.plugins.gobley.rust)
    alias(libs.plugins.gobley.cargo)
    alias(libs.plugins.gobley.uniffi)
    kotlin("plugin.atomicfu") version libs.versions.kotlin.get()
}

System.getenv("DEVENV_PROFILE")?.let { devenvProfile ->
    extensions.configure<RustExtension> {
        toolchainDirectory.set(file("$devenvProfile/bin"))
    }
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xcontext-parameters")
    }

    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    jvm()

    js {
        browser() {
            testTask {
                useKarma {
                    useChromeHeadless()
                }
            }
        }
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.coroutinesCore)
            implementation(libs.compose.runtime)
            implementation(libs.okio)
            implementation(libs.okioFakeFilesystem)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.cryptography.core)
            implementation(libs.cryptography.providerOptimal)
            implementation(libs.uuid)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutinesTest)
        }
    }
}

android {
    namespace = "org.twonote.twonote.shared"
    compileSdk = libs.versions.android.compileSdk.get().toInt()
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
    }
}

cargo {
    // Rust crate lives in /rust/ at the repo root (one level up from :shared)
    packageDirectory = layout.projectDirectory.dir("../rust")
    if (System.getenv("DEVENV_PROFILE") != null) {
        // Devenv provisions every declared target before Gradle starts.
        installTargetBeforeBuild.set(false)
    }

    // Only embed the native lib for the current build host's JVM target.
    builds.jvm {
        embedRustLibrary = (rustTarget == GobleyHost.current.rustTarget)
    }

    // Build and bundle libtwonote_crdt.so for all Android ABIs.
    builds.android {}
}

uniffi {
    generateFromLibrary {
        namespace = "twonote_crdt"
        // Use the JVM host binary for bindgen — Android NDK not required.
        build = GobleyHost.current.rustTarget
    }
}


dokka {
    dokkaSourceSets {
        configureEach {
            if (name.contains("wasmJs") || name.contains("jsMain")) {
                suppress.set(true)
            }
        }
    }
}
