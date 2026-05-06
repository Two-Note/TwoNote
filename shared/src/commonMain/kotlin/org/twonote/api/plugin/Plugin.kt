package org.twonote.api.plugin

import org.twonote.api.TwoNoteKernel

/**
 * The core contract for all extensions in the TwoNote ecosystem.
 *
 * A [Plugin] defines a distinct set of features or capabilities that are dynamically
 * loaded into the [TwoNoteKernel]. It provides hooks into the application's lifecycle,
 * allowing plugins to initialize resources, pause background work, and clean up safely.
 *
 * ### Lifecycle
 * ```text
 *   [Instantiated]
 *         │
 *         ▼
 *       load() ───────┐
 *         │           │
 *         ▼           ▼
 *  ┌─> resume()    unload() <──┐
 *  │      │                    │
 *  │      ▼                    │
 *  └── suspend() ──────────────┘
 * ```
 *
 * ### Example Usage
 * ```kotlin
 * class MarkdownExportPlugin : Plugin {
 *     override val metadata = PluginMeta(id = "org.twonote.export.md", version = "1.0.0")
 *
 *     override suspend fun load(kernel: TwoNoteKernel) {
 *         // Register UI actions or event listeners here
 *     }
 * }
 * ```
 */
interface Plugin {
    /**
     * The definitive manifest and identity for this plugin.
     *
     * The kernel uses this metadata during the loading phase to identify the plugin
     * via its [PluginMeta.namespace], resolve startup [PluginMeta.dependencies],
     * establish event bus routing, and grant required [PluginMeta.capabilities].
     */
    val metadata: PluginMeta;

    /**
     * The primary entry point for the plugin.
     *
     * Called exactly once by the [TwoNoteKernel] when the plugin is registered.
     * Because this is a `suspend` function, you can safely perform asynchronous
     * setup tasks (like reading configuration files or hitting a network endpoint)
     * without blocking the main application thread.
     *
     * @param kernel The host engine instance. Use this to register capabilities,
     * subscribe to events, or interact with other systems.
     */
    suspend fun load(kernel: TwoNoteKernel);

    /**
     * Called when the plugin is being permanently removed or when the application
     * is shutting down.
     *
     * Override this method to release memory, close database connections, or
     * unregister event listeners to prevent memory leaks.
     */
    fun unload() {};

    /**
     * Called when the application goes into the background or the kernel determines
     * that this plugin should temporarily pause execution.
     *
     * Override this method to halt polling, pause animations, or save transient state.
     */
    fun suspend() {};

    /**
     * Called when the application returns to the foreground or the plugin is explicitly
     * woken up after a [suspend] state.
     *
     * Override this method to restart background tasks or refresh stale data.
     */
    fun resume() {};
}