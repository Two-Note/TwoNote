import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsEnvSpec
import org.jetbrains.kotlin.gradle.targets.js.nodejs.NodeJsPlugin
import org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsEnvSpec
import org.jetbrains.kotlin.gradle.targets.wasm.nodejs.WasmNodeJsPlugin

plugins {
    // Centrally defined plugins - 'apply false' prevents execution in the root project,
    // but ensures all subprojects use the same version.
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidLibrary) apply false
    alias(libs.plugins.composeHotReload) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.kotlinJvm) apply false
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.ktor) apply false
    alias(libs.plugins.dokka)
    alias(libs.plugins.gobley.cargo) apply false
    alias(libs.plugins.gobley.rust) apply false
    alias(libs.plugins.gobley.uniffi) apply false
}

// Centrally configure Java version for the entire repository via plugin IDs
subprojects {
    // 1. For Kotlin Multiplatform projects
    plugins.withId("org.jetbrains.kotlin.multiplatform") {
        configure<KotlinMultiplatformExtension> {
            jvmToolchain(21)
        }
    }

    // 2. For pure Kotlin JVM projects (e.g. backend server)
    plugins.withId("org.jetbrains.kotlin.jvm") {
        configure<KotlinJvmProjectExtension> {
            jvmToolchain(21)
        }
    }

    // 3. Java compilation (for all pure Java tasks)
    tasks.withType<JavaCompile> {
        sourceCompatibility = "21"
        targetCompatibility = "21"
    }

    // 4. Android-specific (only applied when the corresponding plugin is active in the subproject)
    plugins.withId("com.android.application") {
        configure<com.android.build.gradle.BaseExtension> {
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_21
                targetCompatibility = JavaVersion.VERSION_21
            }
        }
    }
    plugins.withId("com.android.library") {
        configure<com.android.build.gradle.BaseExtension> {
            compileOptions {
                sourceCompatibility = JavaVersion.VERSION_21
                targetCompatibility = JavaVersion.VERSION_21
            }
        }
    }
}

if (System.getenv("DEVENV_PROFILE") != null) {
    allprojects {
        plugins.withType<NodeJsPlugin> {
            extensions.configure<NodeJsEnvSpec> {
                download = false
            }
        }
        plugins.withType<WasmNodeJsPlugin> {
            extensions.configure<WasmNodeJsEnvSpec> {
                download = false
            }
        }
    }
}

dependencies {
    // Dokka collects documentation from subprojects
    dokka(project(":composeApp"))
    dokka(project(":server"))
    dokka(project(":shared"))
    dokka(project(":plugins:ui"))
    dokka(project(":plugins:filetree"))
    dokka(project(":components"))
    dokka(project(":icons"))
    dokka(project(":plugins:settings"))
    dokka(project(":plugins:settings_ui"))
    dokka(project(":plugins:calendar"))
    dokka(project(":plugins:editor"))
    dokka(project(":plugins:markdown"))
}
