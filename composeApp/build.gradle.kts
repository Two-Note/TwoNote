import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.zip.ZipFile

val generatePluginManifest by tasks.registering {
    val pluginProjects = rootProject.subprojects.filter {
        it.path.startsWith(":plugins:") && it.name != "plugins-processor"
    }

    val kspOutputDirs = pluginProjects.map {
        it.layout.buildDirectory.dir("generated/ksp/metadata/commonMain/resources/META-INF/twonote")
    }

    kspOutputDirs.forEach { dir ->
        inputs.dir(dir).optional(true).withPathSensitivity(PathSensitivity.RELATIVE)
    }

    pluginProjects.forEach { plugin ->
        dependsOn("${plugin.path}:kspCommonMainKotlinMetadata")
    }

    val outputDir = layout.buildDirectory.dir("generated/twonote/src/commonMain/kotlin")
    outputs.dir(outputDir)

    doLast {
        val discoveredPlugins = mutableSetOf<String>()

        kspOutputDirs.forEach { dirProvider ->
            val dir = dirProvider.get().asFile
            if (dir.exists() && dir.isDirectory) {
                dir.listFiles()?.forEach { file ->
                    if (!file.isDirectory && file.name.isNotBlank()) {
                        discoveredPlugins.add(file.name)
                    }
                }
            }
        }

        val manifestFile = outputDir.get().file("org/twonote/generated/GeneratedPluginManifest.kt").asFile
        manifestFile.parentFile.mkdirs()

        var code = "package org.twonote.generated\n\n"
        code += "import org.twonote.api.plugin.PluginManifest\n"
        code += "import org.twonote.api.plugin.Plugin\n\n"
        code += "class GeneratedPluginManifest : PluginManifest {\n"
        code += "    override fun getPlugins(): List<Plugin> = listOf(\n"
        discoveredPlugins.forEach { code += "        ${it}(),\n" }
        code += "    )\n}\n"

        manifestFile.writeText(code)
    }
}

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeHotReload)
    alias(libs.plugins.dokka)
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_21)
        }
    }

    jvm()

    js {
        browser {
            webpackTask {
                output.libraryTarget = "umd"
                // Suppress warnings about missing Node.js modules
                // okio tries to import os and path but they're not needed in browser
            }
            distribution {
                outputDirectory = File("$projectDir/build/distributions/js")
            }
        }
        binaries.executable()
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser {
            commonWebpackConfig {
                devServer = (devServer ?: org.jetbrains.kotlin.gradle.targets.js.webpack.KotlinWebpackConfig.DevServer()).apply {
                    open = "http://localhost:${(System.getenv("NGINX_PORT") ?: "8090")}"
                }
            }
            distribution {
                outputDirectory = File("$projectDir/build/distributions/wasm")
            }
        }
        binaries.executable()
    }

    sourceSets {
        androidMain.dependencies {
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.browser)
        }
        commonMain.dependencies {
            implementation(projects.shared)

            implementation(project(":plugins:ui"))
            implementation(project(":plugins:settings"))
            implementation(project(":plugins:settings_ui"))
            implementation(project(":plugins:info"))
            implementation(project(":plugins:io"))
            implementation(project(":plugins:filetree"))
            implementation(project(":plugins:sync"))
            implementation(project(":plugins:calendar"))
            implementation(project(":plugins:editor"))

            implementation(project(":plugins:markdown"))
            implementation(project(":plugins:pen"))

            implementation(project(":icons"))

            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.compose.components.resources)
            implementation(libs.compose.uiToolingPreview)
            implementation(libs.androidx.lifecycle.viewmodelCompose)
            implementation(libs.androidx.lifecycle.runtimeCompose)
            implementation(libs.kotlinx.coroutinesCore)
            implementation(libs.okio)
            implementation(libs.ktor.http)
            implementation(libs.kotlinx.serialization.json)
        }
        commonMain {
            kotlin.srcDir(generatePluginManifest)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutinesTest)
        }
        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutinesSwing)
        }

        val webMain by creating {
            dependsOn(commonMain.get())
            dependencies {
                implementation(libs.kotlinx.browser)
            }
        }


        jsMain.get().dependsOn(webMain)
        wasmJsMain.get().dependsOn(webMain)

    }
}

// Patch the generated package.json to include yjs BEFORE kotlinNpmInstall runs.
// npm() in wasmJsMain.dependencies{} does not currently populate the generated
// package.json in Kotlin 2.x, so we inject it manually here.

tasks.named("wasmJsPackageJson") {
    val pkgPath = rootProject.layout.buildDirectory.file("wasm/packages/twonote-composeApp/package.json").get().asFile.absolutePath
    doLast {
        val pkgFile = File(pkgPath)
        if (pkgFile.exists()) {
            val content = pkgFile.readText()
            if (!content.contains("\"yjs\"")) {
                val patched = content.replace(
                    "\"dependencies\": {",
                    "\"dependencies\": {\n    \"yjs\": \"13.6.27\","
                )
                if (patched != content) {
                    pkgFile.writeText(patched)
                    println("[patchWasmPackageJson] Injected yjs 13.6.27 into ${pkgFile.path}")
                }
            }
        }
    }
}

tasks.named("jsPackageJson") {
    val pkgPath = rootProject.layout.buildDirectory.file("js/packages/twonote-composeApp/package.json").get().asFile.absolutePath
    doLast {
        val pkgFile = File(pkgPath)
        if (pkgFile.exists()) {
            val content = pkgFile.readText()
            if (!content.contains("\"yjs\"")) {
                val patched = content.replace(
                    "\"dependencies\": {",
                    "\"dependencies\": {\n    \"yjs\": \"13.6.27\","
                )
                if (patched != content) {
                    pkgFile.writeText(patched)
                    println("[patchJsPackageJson] Injected yjs 13.6.27 into ${pkgFile.path}")
                }
            }
        }
    }
}

android {
    namespace = "org.twonote.twonote"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        applicationId = "org.twonote.twonote"
        minSdk = libs.versions.android.minSdk.get().toInt()
        targetSdk = libs.versions.android.targetSdk.get().toInt()
        versionCode = 1
        versionName = "1.0"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    debugImplementation(libs.compose.uiTooling)
}

tasks.withType<JavaExec> {
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}

compose.desktop {
    application {
        mainClass = "org.twonote.twonote.MainKt"

        jvmArgs("--enable-native-access=ALL-UNNAMED")

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "org.twonote.twonote"
            packageVersion = "1.0.0"
            windows { iconFile.set(project.file("src/jvmMain/resources/icon-512.ico")) }
            linux { iconFile.set(project.file("src/jvmMain/resources/icon-512.png")) }
        }
    }
}
