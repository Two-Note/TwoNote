package org.twonote.api.plugin

interface PluginManifest {
    fun getPlugins(): List<Plugin>
}