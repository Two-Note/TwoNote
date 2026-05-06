package org.twonote.api.plugin

/**
 * Marks a [Plugin] for automatic discovery and registration by the kernel.
 *
 * When a plugin class is annotated with `@AutoPlugin`, the host application can
 * automatically detect and initialize it during the startup phase without requiring
 * explicit, manual registration in the host's configuration code.
 *
 * ### Example Usage
 * ```kotlin
 * @AutoPlugin
 * class DarkThemePlugin : Plugin {
 *     override val metadata = PluginMeta(
 *         name = "Dark Theme",
 *         description = "Applies a dark color palette.",
 *         namespace = "org.twonote.theme.dark",
 *         version = "1.0.0"
 *     )
 *
 *     override suspend fun load(kernel: TwoNoteKernel) {
 *         // Automatically executed during kernel startup
 *     }
 * }
 * ```
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.BINARY)
annotation class AutoPlugin
