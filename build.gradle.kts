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

        val enJson = file("src/commonMain/composeResources/files/i18n/en.json")
        if (project.path.startsWith(":plugins:") && enJson.exists()) {
            val pluginName = project.name
            val safePkgSegment = pluginName.replace('-', '_')
            val pkg = "org.twonote.plugins.$safePkgSegment"
            val outputDir = layout.buildDirectory.dir("generated/i18n/kotlin")

            val generateI18nKeys = tasks.register("generateI18nKeys") {
                inputs.file(enJson)
                outputs.dir(outputDir)
                doLast {
                    @Suppress("UNCHECKED_CAST")
                    val jsonMap = groovy.json.JsonSlurper().parse(enJson) as Map<String, Any?>
                    val keys = jsonMap.keys.filter { !it.startsWith("__") }

                    val targetFile = outputDir.get().file("${pkg.replace('.', '/')}/I18nKeys.kt").asFile
                    targetFile.parentFile.mkdirs()

                    val constants = keys.joinToString("\n") { key ->
                        "    const val $key = \"$key\""
                    }

                    targetFile.writeText(
                        """
                        |package $pkg
                        |
                        |import androidx.compose.runtime.Composable
                        |import org.jetbrains.compose.resources.ExperimentalResourceApi
                        |import org.twonote.api.i18n.LocalizedString
                        |import org.twonote.api.i18n.Translations
                        |import org.twonote.api.i18n.loadLocaleNames
                        |import org.twonote.api.i18n.loadTranslations
                        |import org.twonote.api.i18n.localizedString
                        |import org.twonote.api.i18n.rememberLocaleNames
                        |import org.twonote.api.i18n.rememberTranslations
                        |import twonote.plugins.$safePkgSegment.generated.resources.Res
                        |
                        |object I18nKeys {
                        |$constants
                        |}
                        |
                        |@OptIn(ExperimentalResourceApi::class)
                        |@Composable
                        |internal fun rememberPluginTranslations(): Translations =
                        |    rememberTranslations("$pluginName") { Res.readBytes(it) }
                        |
                        |@OptIn(ExperimentalResourceApi::class)
                        |@Composable
                        |internal fun rememberPluginLocaleNames(): Map<String, String> =
                        |    rememberLocaleNames("$pluginName") { Res.readBytes(it) }
                        |
                        |@OptIn(ExperimentalResourceApi::class)
                        |internal fun localized(key: String): LocalizedString =
                        |    localizedString("$pluginName", key) { Res.readBytes(it) }
                        |
                        |@OptIn(ExperimentalResourceApi::class)
                        |internal suspend fun loadPluginTranslations(locale: String): Translations =
                        |    loadTranslations("$pluginName", locale) { Res.readBytes(it) }
                        |
                        |@OptIn(ExperimentalResourceApi::class)
                        |internal suspend fun loadPluginLocaleNames(): Map<String, String> =
                        |    loadLocaleNames("$pluginName") { Res.readBytes(it) }
                        |""".trimMargin()
                    )
                }
            }

            configure<KotlinMultiplatformExtension> {
                sourceSets.named("commonMain") {
                    kotlin.srcDir(generateI18nKeys.map { it.outputs.files.singleFile })
                }
            }

            tasks.matching { it.name.startsWith("ksp") }.configureEach {
                dependsOn(generateI18nKeys)
            }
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
    dokka(project(":plugins:info"))
    dokka(project(":plugins:io"))
    dokka(project(":plugins:sync"))
    dokka(project(":plugins:calendar"))
    dokka(project(":plugins:editor"))
    dokka(project(":plugins:markdown"))
    dokka(project(":plugins:pen"))
    dokka(project(":plugins:background"))
}
