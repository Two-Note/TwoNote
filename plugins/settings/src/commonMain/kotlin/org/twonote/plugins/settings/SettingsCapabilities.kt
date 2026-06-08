package org.twonote.plugins.settings

import org.twonote.api.CapabilityVisibility
import org.twonote.api.TwoNoteKernel
import org.twonote.api.models.FileOperation
import org.twonote.api.models.FileWriteRequest
import org.twonote.api.models.SettingRequest
import org.twonote.api.models.SettingScope
import org.twonote.api.models.SettingWrite
import org.twonote.api.models.SettingChangeEvent
import org.twonote.api.models.AbsoluteSettingRequest
import org.twonote.api.models.AbsoluteSettingWrite
import org.twonote.api.extensions.registerCapability
import org.twonote.api.extensions.sendRequest

/**
 * Registers all settings-related capabilities on the [TwoNoteKernel].
 *
 * Maintains an in-memory cache of both global and workspace settings,
 * lazily loaded from the IO plugin and written back on every mutation.
 *
 * @param globalSettingsPath Relative file name for global settings (e.g. "settings.json").
 * @param workspaceSettingsRelPath Relative path for workspace settings (e.g. ".twonote/settings.json").
 * @return A function that invalidates the workspace cache (call on workspace switch).
 */
internal suspend fun TwoNoteKernel.registerSettingsCapabilities(
    globalSettingsPath: String,
    workspaceSettingsRelPath: String,
): () -> Unit {
    val globalCache = mutableMapOf<String, MutableMap<String, Any?>>()
    var globalLoaded = false
    val workspaceCache = mutableMapOf<String, MutableMap<String, Any?>>()
    var workspaceLoaded = false
    var workspaceRoot: String? = null

    suspend fun loadGlobal() {
        val result = sendRequest<String>(
            "org.twonote.io", "global.read", FileOperation(globalSettingsPath)
        )
        if (result.isSuccess) {
            val content = result.getOrThrow()
            if (content.isNotBlank()) {
                globalCache.clear()
                globalCache.putAll(decodeSettings(content))
            }
        }
        globalLoaded = true
    }

    suspend fun saveGlobal() {
        val clean = globalCache.filterValues { it.isNotEmpty() }
        val content = encodeSettings(clean)
        sendRequest<Unit>(
            "org.twonote.io", "global.write", FileWriteRequest(globalSettingsPath, content)
        )
    }

    suspend fun getWorkspaceRoot(): String? {
        if (workspaceRoot == null) {
            val result = sendRequest<String>(
                "org.twonote.io", "workspace.currentRoot", Unit
            )
            workspaceRoot = result.getOrNull()
        }
        return workspaceRoot
    }

    suspend fun loadWorkspace() {
        workspaceCache.clear()
        val root = getWorkspaceRoot()
        if (root != null) {
            val result = sendRequest<String>(
                "org.twonote.io", "workspace.read", FileOperation(workspaceSettingsRelPath)
            )
            if (result.isSuccess) {
                val content = result.getOrThrow()
                if (content.isNotBlank()) {
                    workspaceCache.putAll(decodeSettings(content))
                }
            }
        }
        workspaceLoaded = true
    }

    suspend fun saveWorkspace() {
        val clean = workspaceCache.filterValues { it.isNotEmpty() }
        val content = encodeSettings(clean)
        sendRequest<Unit>(
            "org.twonote.io", "workspace.write", FileWriteRequest(workspaceSettingsRelPath, content)
        )
    }

    suspend fun cacheFor(scope: SettingScope): MutableMap<String, MutableMap<String, Any?>> =
        when (scope) {
            SettingScope.GLOBAL -> {
                if (!globalLoaded) loadGlobal()
                globalCache
            }
            SettingScope.WORKSPACE -> {
                if (!workspaceLoaded) loadWorkspace()
                workspaceCache
            }
        }

    suspend fun saveFor(scope: SettingScope) = when (scope) {
        SettingScope.GLOBAL -> saveGlobal()
        SettingScope.WORKSPACE -> saveWorkspace()
    }

    fun invalidateWorkspaceCache() {
        workspaceRoot = null
        workspaceLoaded = false
        workspaceCache.clear()
    }

    registerCapability<SettingRequest, Any?>("get", CapabilityVisibility.PUBLIC) { req ->
        val cache = cacheFor(req.scope)
        cache[callerNamespace]?.get(req.key)
    }

    registerCapability<SettingWrite, Unit>("set", CapabilityVisibility.PUBLIC) { req ->
        val cache = cacheFor(req.scope)
        cache.getOrPut(callerNamespace) { mutableMapOf() }[req.key] = req.value
        saveFor(req.scope)
        
        // Publish setting change event to notify the owning plugin
        publishEvent(
            "$callerNamespace.setting.changed",
            SettingChangeEvent(callerNamespace, req.key, req.value, req.scope)
        )
    }

    registerCapability<SettingRequest, Unit>("delete", CapabilityVisibility.PUBLIC) { req ->
        val cache = cacheFor(req.scope)
        cache[callerNamespace]?.remove(req.key)
        saveFor(req.scope)
        
        // Publish setting change event (value = null for delete)
        publishEvent(
            "$callerNamespace.setting.changed",
            SettingChangeEvent(callerNamespace, req.key, null, req.scope)
        )
    }

    registerCapability<AbsoluteSettingRequest, Any?>("getAbsolute", CapabilityVisibility.PROTECTED) { req ->
        val cache = cacheFor(req.scope)
        cache[req.namespace]?.get(req.key)
    }

    registerCapability<AbsoluteSettingWrite, Unit>("setAbsolute", CapabilityVisibility.PROTECTED) { req ->
        val cache = cacheFor(req.scope)
        cache.getOrPut(req.namespace) { mutableMapOf() }[req.key] = req.value
        saveFor(req.scope)
        
        // Publish setting change event for the target namespace
        publishEvent(
            "${req.namespace}.setting.changed",
            SettingChangeEvent(req.namespace, req.key, req.value, req.scope)
        )
    }

    registerCapability<AbsoluteSettingRequest, Unit>("deleteAbsolute", CapabilityVisibility.PROTECTED) { req ->
        val cache = cacheFor(req.scope)
        cache[req.namespace]?.remove(req.key)
        saveFor(req.scope)
        
        // Publish setting change event for the target namespace (value = null for delete)
        publishEvent(
            "${req.namespace}.setting.changed",
            SettingChangeEvent(req.namespace, req.key, null, req.scope)
        )
    }

    registerCapability<SettingScope, Map<String, List<String>>>("listAll", CapabilityVisibility.PROTECTED) { scope ->
        val cache = cacheFor(scope)
        cache.mapValues { it.value.keys.toList() }
    }

    return ::invalidateWorkspaceCache
}
