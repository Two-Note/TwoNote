import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.targets.js.dsl.ExperimentalDistributionDsl
import java.io.File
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
        @OptIn(ExperimentalDistributionDsl::class)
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

    @OptIn(ExperimentalWasmDsl::class, ExperimentalDistributionDsl::class)
    wasmJs {
        @OptIn(ExperimentalDistributionDsl::class)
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
            implementation(project(":plugins:plugin-loader"))
            implementation(project(":plugins:plugin-store"))
            implementation(project(":plugins:filetree"))
            implementation(project(":plugins:sync"))
            implementation(project(":plugins:calendar"))
            implementation(project(":plugins:editor"))

            implementation(project(":plugins:markdown"))
            implementation(project(":plugins:pen"))
            implementation(project(":plugins:background"))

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
            if (System.getProperty("os.name").lowercase().contains("linux")) {
                implementation("io.github.okhsunrog:krwin-toolkit:0.1.0")
            }
        }
        if (System.getProperty("os.name").lowercase().contains("linux")) {
            jvmMain {
                kotlin.srcDir("src/linuxJvmMain/kotlin")
            }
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

// Patch the generated package.json to include yjs and pdfjs-dist BEFORE kotlinNpmInstall runs.
// npm() in wasmJsMain.dependencies{} does not currently populate the generated
// package.json in Kotlin 2.x, so we inject it manually here.
// All path resolution is at CONFIGURATION time. The doLast closures only capture
// serializable String/File values (NOT project/rootProject/layout references),
// which is required for Gradle configuration cache compatibility.

tasks.named("wasmJsPackageJson") {
    val pkgPath = rootProject.layout.buildDirectory
        .dir("wasm/packages/twonote-composeApp").get().file("package.json").asFile.absolutePath
    doLast {
        val pkgFile = File(pkgPath)
        if (!pkgFile.exists()) return@doLast
        val content = pkgFile.readText()
        val deps = mapOf("yjs" to "13.6.27", "pdfjs-dist" to "3.11.174")
        var patched = content
        for ((name, version) in deps) {
            if (patched.contains("\"$name\"")) continue
            val replaced = patched.replace(
                "\"dependencies\": {",
                "\"dependencies\": {\n    \"$name\": \"$version\","
            )
            if (replaced != patched) {
                println("[patchPkgJson] Injected $name $version into ${pkgFile.path}")
            }
            patched = replaced
        }
        if (patched != content) pkgFile.writeText(patched)
    }
}

tasks.named("jsPackageJson") {
    val pkgPath = rootProject.layout.buildDirectory
        .dir("js/packages/twonote-composeApp").get().file("package.json").asFile.absolutePath
    doLast {
        val pkgFile = File(pkgPath)
        if (!pkgFile.exists()) return@doLast
        val content = pkgFile.readText()
        val deps = mapOf("yjs" to "13.6.27", "pdfjs-dist" to "3.11.174")
        var patched = content
        for ((name, version) in deps) {
            if (patched.contains("\"$name\"")) continue
            val replaced = patched.replace(
                "\"dependencies\": {",
                "\"dependencies\": {\n    \"$name\": \"$version\","
            )
            if (replaced != patched) {
                println("[patchPkgJson] Injected $name $version into ${pkgFile.path}")
            }
            patched = replaced
        }
        if (patched != content) pkgFile.writeText(patched)
    }
}

// Copy pdf.worker.min.js alongside the app so pdf.js can find it.
tasks.named("wasmJsBrowserDevelopmentWebpack") {
    val srcPath = rootProject.layout.buildDirectory
        .dir("wasm/node_modules/pdfjs-dist/build").get().file("pdf.worker.min.js").asFile.absolutePath
    val outPath = rootProject.layout.buildDirectory
        .dir("wasm/packages/twonote-composeApp").get().asFile.absolutePath
    doLast {
        val src = File(srcPath)
        if (!src.exists()) return@doLast
        val outDir = File(outPath); outDir.mkdirs()
        src.copyTo(File(outDir, "pdf.worker.min.js"), overwrite = true)
    }
}
tasks.named("wasmJsBrowserProductionWebpack") {
    val srcPath = rootProject.layout.buildDirectory
        .dir("wasm/node_modules/pdfjs-dist/build").get().file("pdf.worker.min.js").asFile.absolutePath
    val outPath = rootProject.layout.buildDirectory
        .dir("wasm/packages/twonote-composeApp").get().asFile.absolutePath
    doLast {
        val src = File(srcPath)
        if (!src.exists()) return@doLast
        val outDir = File(outPath); outDir.mkdirs()
        src.copyTo(File(outDir, "pdf.worker.min.js"), overwrite = true)
    }
}
tasks.named("wasmJsBrowserDistribution") {
    val srcPath = rootProject.layout.buildDirectory
        .dir("wasm/node_modules/pdfjs-dist/build").get().file("pdf.worker.min.js").asFile.absolutePath
    val outPath = layout.projectDirectory.dir("build/distributions/wasm").asFile.absolutePath
    doLast {
        val src = File(srcPath)
        if (!src.exists()) return@doLast
        val outDir = File(outPath); outDir.mkdirs()
        src.copyTo(File(outDir, "pdf.worker.min.js"), overwrite = true)
    }
}

tasks.named("jsBrowserDevelopmentWebpack") {
    val srcPath = rootProject.layout.buildDirectory
        .dir("js/node_modules/pdfjs-dist/build").get().file("pdf.worker.min.js").asFile.absolutePath
    val outPath = rootProject.layout.buildDirectory
        .dir("js/packages/twonote-composeApp").get().asFile.absolutePath
    doLast {
        val src = File(srcPath)
        if (!src.exists()) return@doLast
        val outDir = File(outPath); outDir.mkdirs()
        src.copyTo(File(outDir, "pdf.worker.min.js"), overwrite = true)
    }
}
tasks.named("jsBrowserProductionWebpack") {
    val srcPath = rootProject.layout.buildDirectory
        .dir("js/node_modules/pdfjs-dist/build").get().file("pdf.worker.min.js").asFile.absolutePath
    val outPath = rootProject.layout.buildDirectory
        .dir("js/packages/twonote-composeApp").get().asFile.absolutePath
    doLast {
        val src = File(srcPath)
        if (!src.exists()) return@doLast
        val outDir = File(outPath); outDir.mkdirs()
        src.copyTo(File(outDir, "pdf.worker.min.js"), overwrite = true)
    }
}
tasks.named("jsBrowserDistribution") {
    val srcPath = rootProject.layout.buildDirectory
        .dir("js/node_modules/pdfjs-dist/build").get().file("pdf.worker.min.js").asFile.absolutePath
    val outPath = layout.projectDirectory.dir("build/distributions/js").asFile.absolutePath
    doLast {
        val src = File(srcPath)
        if (!src.exists()) return@doLast
        val outDir = File(outPath); outDir.mkdirs()
        src.copyTo(File(outDir, "pdf.worker.min.js"), overwrite = true)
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

        buildTypes.release.proguard {
            configurationFiles.from(project.file("compose-desktop.pro"))
        }
    }
}
