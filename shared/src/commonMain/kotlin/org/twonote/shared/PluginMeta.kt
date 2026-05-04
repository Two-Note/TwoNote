package org.twonote.shared


data class PluginMeta(
    val name: String,
    val description: String,
    val namespace: String,
    val version: String,
    val dependencies: List<String> = emptyList(),
    val publishedEvents: List<String> = emptyList(),
    val subscribedEvents: List<String> = emptyList(),
    val capabilities: List<String> = emptyList(),
)