import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

fun getGitSha(): String {
    return try {
        providers.exec {
            commandLine("git", "rev-parse", "--short", "HEAD")
        }.standardOutput.asText.get().trim()
    } catch (e: Exception) {
        "unknown"
    }
}

fun getGitBranch(): String {
    return try {
        providers.exec {
            commandLine("git", "rev-parse", "--abbrev-ref", "HEAD")
        }.standardOutput.asText.get().trim()
    } catch (e: Exception) {
        "unknown"
    }
}

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    id("com.github.gmazzo.buildconfig") version "6.0.9"
    alias(libs.plugins.ksp)
}

kotlin {
    androidTarget()
    jvm()

    js {
        browser()
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":shared"))
            implementation(project(":components"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.okio)
        }
    }
}

android {
    namespace = "org.twonote.plugins.info"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
    }
}

buildConfig {
    buildConfigField("APP_VERSION", provider { "\"${project.version}\"" })
    buildConfigField("String", "GIT_SHA", "\"${getGitSha()}\"")
    buildConfigField("String", "GIT_BRANCH", "\"${getGitBranch()}\"")
}

dependencies {
    add("kspCommonMainMetadata", project(":plugins-processor"))
}
