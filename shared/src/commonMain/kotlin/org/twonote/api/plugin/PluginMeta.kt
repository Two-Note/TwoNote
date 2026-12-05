package org.twonote.api.plugin

/**
 * The definitive manifest and identity for a TwoNote [Plugin].
 *
 * This metadata is used by the kernel during the loading phase to resolve
 * dependencies, establish event bus routing, and grant necessary capabilities
 * before the plugin is actively started.
 *
 * ### Example
 * ```kotlin
 * val meta = PluginMeta(
 *     name = "Markdown Exporter",
 *     description = "Exports notes to standard Markdown format.",
 *     namespace = "org.twonote.export.md",
 *     version = "1.2.0",
 *     capabilities = listOf("org.twonote.io.write")
 * )
 * ```
 *
 * @property name The human-readable display name of the plugin (e.g., `"Markdown Exporter"`).
 * @property description A brief explanation of what this plugin does and what features it provides.
 * @property namespace The globally unique identifier for this plugin, typically using reverse-domain notation (e.g., `"org.twonote.export.md"`). This is used as the primary key for dependency resolution.
 * @property version The semantic version string of this plugin (e.g., `"1.0.0"`).
 * @property dependencies A list of [namespace] strings representing other plugins that must be successfully loaded *before* this plugin can start.
 * @property publishedEvents A list of topic patterns this plugin is allowed to broadcast.
 * Note: You always have implicit permission to publish to topics starting with
 * your own namespace; you do not need to list them here. Supports wildcards via [org.twonote.api.TopicMatcher]
 * @property subscribedEvents A list of topic patterns this plugin is allowed to listen to.
 * Note: You always have implicit permission to listen to topics starting with
 * your own namespace; you do not need to list them here. Supports wildcards via [org.twonote.api.TopicMatcher]
 * @property capabilities A list of required permission patterns. Supports wildcards via [org.twonote.api.TopicMatcher].
 * @property contracts A list of contract IDs (e.g. [org.twonote.api.contracts.CoreContracts]) that this plugin implements.
 */
data class PluginMeta(
    val name: String,
    val description: String,
    val namespace: String,
    val version: String,
    val dependencies: List<String> = emptyList(),
    val publishedEvents: List<String> = emptyList(),
    val subscribedEvents: List<String> = emptyList(),
    val capabilities: List<String> = emptyList(),
    val contracts: List<String> = emptyList(),
)