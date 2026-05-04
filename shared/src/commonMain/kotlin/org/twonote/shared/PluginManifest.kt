package org.twonote.shared

interface PluginManifest {
    fun getPlugins(): List<Plugin>
}