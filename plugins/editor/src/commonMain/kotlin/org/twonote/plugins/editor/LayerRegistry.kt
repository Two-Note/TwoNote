package org.twonote.plugins.editor

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.twonote.api.models.LayerPluginInfo
import org.twonote.api.models.LayerType
import org.twonote.plugins.editor.models.LayerPlugin
import org.twonote.plugins.editor.models.ModeDefinition

/**
 * A thread-safe registry for layer plugins and their associated mode definitions.
 *
 * Layer plugins register themselves as [LayerPlugin] objects via [register].
 * The primary key is a **pluginId** in the format `"namespace:localName"` derived
 * from the kernel-verified [namespace] parameter and the plugin's [LayerPlugin.localName].
 *
 * Each plugin provides a [LayerType], display name, mode definitions,
 * and a factory for creating [org.twonote.plugins.editor.models.LayerInstance]
 * objects per open editor instance.
 *
 * Mode definitions are automatically registered from [LayerPlugin.modes] during
 * plugin registration and cleaned up on unregistration. Mode IDs are scoped to
 * `"$pluginId:$modeId"` for global uniqueness. They can also be managed
 * independently via [registerMode], [unregisterModes], etc.
 *
 * All mutations are protected by a [Mutex] to prevent concurrent modification in
 * KMP's multi-threaded environments, following the same pattern used by
 * [org.twonote.kernel.CoreTwoNoteKernel].
 *
 * Internal helper methods that must be called from within an already-acquired
 * [mutex] lock are named with an `Unsafe` suffix and annotated [@[Unsafe]].
 * Callers are responsible for ensuring [mutex.withLock] is already held.
 */
class LayerRegistry {

    private val mutex = Mutex()

    /** Keyed by pluginId (`"namespace:localName"`). */
    private val registrations = mutableMapOf<String, LayerPlugin>()

    /** Keyed by pluginId, values are [ModeDefinition] lists with scoped IDs. */
    private val modes = mutableMapOf<String, List<ModeDefinition>>()

    /** Compose-observable list of `(pluginId, ModeDefinition)` pairs. */
    private val _observedModes = mutableStateListOf<Pair<String, ModeDefinition>>()
    val observedModes: SnapshotStateList<Pair<String, ModeDefinition>> = _observedModes

    // -----------------------------------------------------------------------
    // Layer plugin registry
    // -----------------------------------------------------------------------

    /**
     * Registers a [LayerPlugin] under the given [namespace].
     *
     * The [namespace] is the kernel-verified identity of the registering plugin
     * (from [org.twonote.api.RequestContext.callerNamespace]) and is combined
     * with [LayerPlugin.localName] to form the internal pluginId key:
     * `"$namespace:${plugin.localName}"`.
     *
     * Mode definitions from [LayerPlugin.modes] are stored with scoped IDs
     * (`"$pluginId:$modeId"`) to guarantee global uniqueness.
     *
     * @param namespace The kernel-verified namespace to register the plugin under.
     * @param plugin The [LayerPlugin] to register.
     * @return `true` if registration succeeded, `false` if the namespace is blank
     *         or a plugin with the same pluginId is already registered.
     */
    suspend fun register(namespace: String, plugin: LayerPlugin): Boolean = mutex.withLock {
        if (namespace.isBlank()) return@withLock false
        val pluginId = "$namespace:${plugin.localName}"
        if (registrations.containsKey(pluginId)) return@withLock false
        registrations[pluginId] = plugin

        val modeList = plugin.modes.map { mode ->
            val scopedId = "$pluginId:${mode.id}"
            ModeDefinition(id = scopedId, displayName = mode.displayName, iconName = mode.iconName)
        }
        modes[pluginId] = modeList
        modeList.forEach { mode ->
            _observedModes.add(pluginId to mode)
        }
        true
    }

    /**
     * Returns the [LayerPlugin] for the given [pluginId], or `null` if
     * no plugin is registered with that identifier.
     *
     * @param pluginId The full pluginId in the format `"namespace:localName"`.
     */
    suspend fun getPluginByPluginId(pluginId: String): LayerPlugin? = mutex.withLock {
        registrations[pluginId]
    }

    /**
     * Returns all registered layer plugins that match the given [LayerType].
     */
    suspend fun listByType(layerType: LayerType): List<LayerPluginInfo> = mutex.withLock {
        registrations.entries
            .filter { it.value.layerType == layerType }
            .map { (pluginId, plugin) ->
                val ns = pluginId.substringBefore(":")
                LayerPluginInfo(pluginId, ns, plugin.layerType, plugin.displayName, plugin.localizedDisplayName)
            }
    }

    /**
     * Returns info for all registered layer plugins regardless of type.
     */
    suspend fun getAllLayerPlugins(): List<LayerPluginInfo> = mutex.withLock {
        registrations.entries.map { (pluginId, plugin) ->
            val ns = pluginId.substringBefore(":")
            LayerPluginInfo(pluginId, ns, plugin.layerType, plugin.displayName, plugin.localizedDisplayName)
        }
    }

    /**
     * Unregisters a layer plugin by [pluginId] and removes all of its mode definitions.
     *
     * @param pluginId The pluginId (`"namespace:localName"`) to unregister.
     * @return `true` if the plugin was found and removed, `false` otherwise.
     */
    suspend fun unregister(pluginId: String): Boolean = mutex.withLock {
        if (!registrations.containsKey(pluginId)) return@withLock false
        registrations.remove(pluginId)
        unregisterPluginIdUnsafe(pluginId)
        true
    }

    /**
     * Unregisters all plugins registered under the given [namespace] and removes
     * all their mode definitions.
     *
     * Matches any pluginId that starts with `"$namespace:"`.
     */
    suspend fun unregisterNamespace(namespace: String) = mutex.withLock {
        registrations.keys.filter { it.startsWith("$namespace:") }.forEach { pluginId ->
            registrations.remove(pluginId)
            unregisterPluginIdUnsafe(pluginId)
        }
    }

    /**
     * Checks whether a layer plugin is registered under the given namespace.
     *
     * Returns `true` if any pluginId starts with `"$namespace:"` or matches
     * [namespace] directly.
     */
    suspend fun isRegistered(namespace: String): Boolean = mutex.withLock {
        registrations.containsKey(namespace)
            || registrations.keys.any { it.startsWith("$namespace:") }
    }

    // -----------------------------------------------------------------------
    // Mode definition registry
    // -----------------------------------------------------------------------

    /**
     * Returns all mode definitions registered for the given [pluginId].
     */
    suspend fun getModesByPluginId(pluginId: String): List<ModeDefinition> = mutex.withLock {
        modes[pluginId] ?: emptyList()
    }

    /**
     * Registers a mode definition under the given [pluginId].
     *
     * @param pluginId The pluginId this mode belongs to.
     * @param mode The [ModeDefinition] to register.
     * @return `true` if registration succeeded, `false` if a mode with the same
     *         scoped ID is already registered.
     */
    suspend fun registerMode(pluginId: String, mode: ModeDefinition): Boolean = mutex.withLock {
        val current = modes[pluginId] ?: emptyList()
        if (current.any { it.id == mode.id }) return@withLock false
        modes[pluginId] = current + mode
        _observedModes.add(pluginId to mode)
        true
    }

    /**
     * Returns all mode definitions registered for the given layer [namespace].
     *
     * Matches all pluginIds that start with `"$namespace:"`.
     */
    suspend fun getModesByLayer(namespace: String): List<ModeDefinition> = mutex.withLock {
        modes.filterKeys { it.startsWith("$namespace:") }.values.flatten()
    }

    /**
     * Returns all `(pluginId, ModeDefinition)` entries across all layer plugins.
     */
    suspend fun getAllModeEntries(): List<Pair<String, ModeDefinition>> = mutex.withLock {
        modes.flatMap { (pluginId, modeList) ->
            modeList.map { pluginId to it }
        }
    }

    /**
     * Returns the mode definition by [scopedId] (format: `"pluginId:modeId"`).
     *
     * @param scopedId The globally unique scoped mode ID.
     * @return The matching [ModeDefinition], or `null` if not found.
     */
    suspend fun getMode(scopedId: String): ModeDefinition? = mutex.withLock {
        val lastColon = scopedId.lastIndexOf(':')
        if (lastColon <= 0) return@withLock null
        val pluginId = scopedId.substring(0, lastColon)
        modes[pluginId]?.firstOrNull { it.id == scopedId }
    }

    /**
     * Removes all mode definitions registered under the given [pluginId].
     */
    suspend fun unregisterModes(pluginId: String) = mutex.withLock {
        unregisterPluginIdUnsafe(pluginId)
    }

    // -----------------------------------------------------------------------
    // Unsafe helpers — callers must hold mutex.withLock
    // -----------------------------------------------------------------------

    /** Returns the mode for [modeId]/[layerNamespace] without acquiring the mutex. */
    private fun getModeUnsafe(modeId: String, layerNamespace: String): ModeDefinition? {
        val pluginId = registrations.keys.firstOrNull { it.startsWith("$layerNamespace:") }
            ?: return null
        return modes[pluginId]?.firstOrNull { it.id.endsWith(":$modeId") || it.id == modeId }
    }

    /** Removes modes and observed entries for a single pluginId. */
    private fun unregisterPluginIdUnsafe(pluginId: String) {
        modes.remove(pluginId)
        _observedModes.removeAll { it.first == pluginId }
    }
}
