package org.twonote.plugins.editor

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import org.twonote.api.CapabilityVisibility
import org.twonote.api.CoreUISlots
import org.twonote.api.LocalAppKernel
import org.twonote.api.PluginUIFactory
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.getSettingOrDefault
import org.twonote.api.extensions.logE
import org.twonote.api.extensions.logI
import org.twonote.api.extensions.onSettingChanged
import org.twonote.api.extensions.registerCapability
import org.twonote.api.extensions.registerSettingSchema
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.EditorOpenRequest
import org.twonote.api.models.FileEvent
import org.twonote.api.models.CreateDocumentRequest
import org.twonote.api.models.LayerPluginInfo
import org.twonote.api.models.LayerRegistrationResult
import org.twonote.api.models.LayerType
import org.twonote.api.models.ModeChangeRequest
import org.twonote.api.models.SchemaEntry
import org.twonote.api.models.SettingType
import org.twonote.api.models.SettingsSchema
import org.twonote.api.models.UIHint
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.plugins.editor.models.FrontmatterLayer
import org.twonote.plugins.editor.models.LayerContext
import org.twonote.plugins.editor.models.LayerInstance
import org.twonote.plugins.editor.models.LayerPlugin
import org.twonote.plugins.editor.models.LayoutAnchor

/**
 * Proper [LayerContext] implementation wired to an active [EditorSession].
 *
 * @property instanceId The session ID of the owning [EditorSession].
 * @property session The active [EditorSession] backing this context.
 */
private class LayerContextImpl(
    override val instanceId: String,
    private val session: EditorSession,
    private val layerKey: String,
) : LayerContext {

    /** Per-layer focus requester — associated in composition via [Modifier.focusRequester]. */
    private val focusRequester = FocusRequester()

    override val activeModeId: StateFlow<String> = session.activeModeId.asStateFlow()
    override val isReadOnly: StateFlow<Boolean> = MutableStateFlow(false)
    override val scrollOffset: StateFlow<Int> = session.scrollOffset.asStateFlow()
    override val panOffsetX: StateFlow<Float> = session.panOffsetX.asStateFlow()
    override val zoomScale: StateFlow<Float> = session.zoomScale.asStateFlow()
    override val viewportHeight: StateFlow<Int> = session.viewportHeight.asStateFlow()
    override val anchors: StateFlow<Map<String, LayoutAnchor>> = session.anchors.asStateFlow()

    /** Delegates to [EditorSession.filePath] for the workspace-relative document path. */
    override val filePath: String get() = session.filePath

    override fun requestFocus() {
        focusRequester.requestFocus()
    }

    override fun dispatchModeChange(newMode: String) {
        session.activeModeId.value = newMode
    }

    override fun updateScrollOffset(offset: Int) {
        session.setScrollOffset(offset)
    }

    override fun updatePanAndZoom(panX: Float, zoom: Float) {
        session.setPanAndZoom(panX, zoom)
    }

    override fun reportAnchors(anchors: Map<String, LayoutAnchor>) {
        session.setLayerAnchors(layerKey, anchors)
    }

    override fun queryLayerState(globalLayerId: String): String? {
        return session.zombieLayerData[globalLayerId]
    }

    override fun reportContentHeight(height: Int) {
        session.layerContentHeights[layerKey] = height
        session.contentHeight.value = session.layerContentHeights.values.maxOrNull() ?: 0
    }
}

@AutoPlugin
class EditorPlugin : Plugin {

    override val metadata = PluginMeta(
        name = "Editor",
        description = "Multi-layer editor coordinating background, main, and overlay plugins",
        namespace = "org.twonote.editor",
        version = "1.0.0",
        capabilities = listOf(
            "org.twonote.io.workspace.read",
            "org.twonote.io.workspace.readBytes",
            "org.twonote.io.workspace.write",
            "org.twonote.io.workspace.currentRoot",
            "org.twonote.ui.open",
            "org.twonote.settings.*",
        ),
        dependencies = listOf(
            "org.twonote.ui@^1.0.0",
            "org.twonote.io@^1.0.0",
            "org.twonote.settings@^1.0.0",
        ),
        subscribedEvents = listOf(
            "org.twonote.ui.tab.closed",
            "org.twonote.ui.setting.changed",
            "file_changed",
            "plugin_unloaded",
        ),
        contracts = listOf(org.twonote.api.contracts.CoreContracts.EDITOR_LAYER),
    )

    override suspend fun load(kernel: TwoNoteKernel) {
        val layerRegistry = LayerRegistry()
        val editorManager = EditorManager(kernel, layerRegistry)

        var defaultTool = "TEXT"
        kernel.registerSettingSchema(
            SettingsSchema(
                pluginNamespace = "org.twonote.editor",
                localizedPluginName = localized(I18nKeys.pluginName),
                entries = listOf(
                    SchemaEntry(
                        key = "defaultTool",
                        displayName = "Default Editor Tool",
                        type = SettingType.ENUM,
                        description = "Tool selected automatically when opening or creating a note",
                        uiHint = UIHint.DROPDOWN,
                        defaultValue = "TEXT",
                        options = listOf("TEXT", "PEN"),
                        localizedDisplayName = localized(I18nKeys.defaultTool),
                        localizedDescription = localized(I18nKeys.defaultToolDescription),
                        localizedOptions = mapOf(
                            "TEXT" to localized(I18nKeys.text),
                            "PEN" to localized(I18nKeys.pen),
                        ),
                    )
                ),
            )
        )
        defaultTool = (kernel.getSettingOrDefault("defaultTool", "TEXT") as? String)
            ?.takeIf { it == "TEXT" || it == "PEN" } ?: "TEXT"
        kernel.onSettingChanged<String>("org.twonote.editor", "defaultTool") { value ->
            if (value == "TEXT" || value == "PEN") {
                defaultTool = value
            }
        }

        suspend fun resolveDefaultModeId(layers: List<LayerInstance<*>>): String {
            val currentTool = (kernel.getSettingOrDefault("defaultTool", defaultTool) as? String)
                ?.takeIf { it == "TEXT" || it == "PEN" } ?: defaultTool
            if (currentTool == "PEN") {
                val penLayer = layers.firstOrNull { it.layerType == LayerType.OVERLAY }
                if (penLayer != null) {
                    val penMode = layerRegistry.getPluginByPluginId(penLayer.pluginId)
                        ?.modes?.firstOrNull()?.id ?: "draw"
                    return "${penLayer.pluginId}:$penMode"
                }
            }
            val mainLayer = layers.firstOrNull { it.layerType == LayerType.MAIN }
            val mainMode = mainLayer?.let {
                layerRegistry.getPluginByPluginId(it.pluginId)?.modes?.firstOrNull()?.id
            } ?: "edit"
            return "${mainLayer?.pluginId ?: "org.twonote.markdown:markdown"}:$mainMode"
        }

        // -------------------------------------------------------------------
        // registerLayer — PROTECTED
        // Layer plugins call this to register themselves with the editor.
        // -------------------------------------------------------------------
        kernel.registerCapability<Map<String, Any>, LayerRegistrationResult>(
            name = "registerLayer",
            visibility = CapabilityVisibility.PROTECTED
        ) { payload ->
            val plugin = payload["plugin"] as? LayerPlugin
                ?: throw IllegalArgumentException("Missing required field: 'plugin' (LayerPlugin)")
            val registered = layerRegistry.register(callerNamespace, plugin)
            LayerRegistrationResult(success = registered)
        }

        // -------------------------------------------------------------------
        // getEditorManager — PROTECTED
        // Provides access to the EditorManager singleton for callers that need
        // session enumeration or direct session access.
        // -------------------------------------------------------------------
        kernel.registerCapability<Unit, EditorManager>(
            name = "getEditorManager",
            visibility = CapabilityVisibility.PROTECTED
        ) {
            editorManager
        }

        // -------------------------------------------------------------------
        // editor.getContent — PUBLIC
        // Returns the current in-memory serialized content for the given file
        // path, or null if no session is open for that path.
        // Used by the sync engine to include unsaved edits in CRDT diffs and
        // server pushes without waiting for the 2-second auto-save debounce.
        // -------------------------------------------------------------------
        kernel.registerCapability<String, String?>(
            name = "editor.getContent",
            visibility = CapabilityVisibility.PUBLIC
        ) { filePath ->
            editorManager.getContentIfOpen(filePath)
        }

        // -------------------------------------------------------------------
        // open — PROTECTED
        // Opens an editor session for the given file path, creating layer
        // instances from frontmatter data and registering UI slots.
        // -------------------------------------------------------------------
        val json = Json { ignoreUnknownKeys = true }

        /**
         * Registers the TOOLBAR_TOP and CENTER UI slots for an active editor session.
         * Used by both [open] and [createDocument] capability handlers.
         *
         * @return `true` if both slots registered successfully.
         */
        suspend fun registerEditorSessionUI(
            session: EditorSession,
            kernel: TwoNoteKernel,
            layerRegistry: LayerRegistry,
            filePath: String,
            tabFileName: String = filePath.substringAfterLast("/"),
        ): Boolean {
            val tabId = "editor:${filePath}"

            val toolbarOk = kernel.sendRequest<Boolean>(
                targetNamespace = "org.twonote.ui",
                action = "open",
                payload = mapOf(
                    "slot" to CoreUISlots.TOOLBAR_TOP,
                    "id" to "editor-toolbar:${filePath}",
                    "factory" to PluginUIFactory { _ ->
                        EditorToolbarComposable(
                            session = session,
                            layerRegistry = layerRegistry,
                        )
                    },
                    "payload" to mapOf("tabId" to tabId)
                )
            ).getOrNull() ?: return false

            val centerOk = kernel.sendRequest<Boolean>(
                targetNamespace = "org.twonote.ui",
                action = "open",
                payload = mapOf(
                    "slot" to CoreUISlots.CENTER,
                    "id" to tabId,
                    "factory" to PluginUIFactory { ctx ->
                        CompositionLocalProvider(LocalAppKernel provides kernel) {
                            EditorComposable(
                                session = session,
                            )
                        }
                    },
                    "payload" to mapOf("fileName" to tabFileName)
                )
            ).getOrNull() ?: return false

            return toolbarOk && centerOk
        }

        kernel.registerCapability<EditorOpenRequest, Boolean>(
            name = "open",
            visibility = CapabilityVisibility.PROTECTED
        ) { request ->
            val tabFileName = request.displayName ?: request.filePath.substringAfterLast("/")
            // If file is already open, just focus the existing tab
            val existingSession = editorManager.getSessionByFilePath(request.filePath)
            if (existingSession != null) {
                registerEditorSessionUI(existingSession, kernel, layerRegistry, request.filePath, tabFileName)
                return@registerCapability true
            }

            val document = try {
                editorManager.loadDocument(request.filePath)
            } catch (e: IllegalArgumentException) {
                kernel.logE("Failed to open: $request", e)
                return@registerCapability false
            }

            // 1. Create session first so session.sessionId is available for instanceId
            val session = editorManager.openSession(
                filePath = request.filePath,
                layers = emptyList(),
            )

            // 2. Categorise frontmatter entries by layer type
            val layersByType = mutableMapOf<LayerType, MutableList<Triple<String, FrontmatterLayer, LayerPlugin>>>()
            val zombieData = mutableMapOf<String, String>()

            for ((key, fmLayer) in document.frontmatter.layers) {
                if (key == "twonote:meta") continue

                val actualPluginId = if (fmLayer.plugin.isNotBlank()) fmLayer.plugin else key
                val plugin = layerRegistry.getPluginByPluginId(actualPluginId)

                if (plugin != null) {
                    layersByType.getOrPut(plugin.layerType) { mutableListOf() }
                        .add(Triple(actualPluginId, fmLayer, plugin))
                } else {
                    // Missing plugin — preserve content as zombie data
                    val isMainLayer = actualPluginId == document.meta.main_layer || key == "MAIN"
                    val content = if (isMainLayer) {
                        document.body
                    } else {
                        val element = fmLayer.data?.get("content")
                        if (element is JsonPrimitive && element.isString) {
                            element.content
                        } else {
                            element?.toString() ?: ""
                        }
                    }
                    zombieData[actualPluginId] = content
                }
            }

            // If no MAIN layer was found in frontmatter, look it up from document meta
            if (layersByType[LayerType.MAIN].isNullOrEmpty() && document.meta.main_layer != null) {
                val mainPlugin = layerRegistry.getPluginByPluginId(document.meta.main_layer)
                if (mainPlugin != null) {
                    layersByType.getOrPut(LayerType.MAIN) { mutableListOf() }
                        .add(Triple(document.meta.main_layer, FrontmatterLayer(plugin = document.meta.main_layer), mainPlugin))
                } else {
                    // Main plugin not available — preserve body as zombie data
                    zombieData[document.meta.main_layer] = document.body
                }
            }

            // 3. Create instances in type order: BACKGROUND → MAIN → OVERLAY
            val collectedLayers = mutableListOf<LayerInstance<*>>()
            val layerTypesToCreate = listOf(LayerType.BACKGROUND, LayerType.MAIN, LayerType.OVERLAY)

            for (layerType in layerTypesToCreate) {
                val entries = layersByType[layerType] ?: continue
                for ((pluginId, fmLayer, plugin) in entries) {
                    val context = LayerContextImpl(
                        instanceId = session.sessionId,
                        session = session,
                        layerKey = pluginId,
                    )
                    val instance = plugin.createInstance(session.sessionId, context)

                    val contentElement = fmLayer.data?.get("content")
                    if (layerType == LayerType.MAIN) {
                        if (document.body.isNotEmpty()) {
                            instance.restoreStateFromDecoded(document.body)
                        }
                    } else if (contentElement != null) {
                        @Suppress("UNCHECKED_CAST")
                        /* stateSerializer matches the instance's state type T by construction —
                           the plugin that created this instance also provided the serializer. */
                        val serializer = plugin.stateSerializer as KSerializer<Any>
                        try {
                            val decoded = json.decodeFromJsonElement(serializer, contentElement)
                            instance.restoreStateFromDecoded(decoded)
                        } catch (_: Exception) {
                            // Schema mismatch or incompatible format — leave state at default
                        }
                    }

                    collectedLayers.add(instance)
                }
            }

            // 4. Require at least one MAIN layer
            if (collectedLayers.none { it.layerType == LayerType.MAIN }) {
                editorManager.closeSession(session.sessionId)
                kernel.logE("No MAIN Layer selected: ${collectedLayers.joinToString("; ") { i -> i.pluginId }}")
                return@registerCapability false
            }

            // 5. Populate session
            session.layers.addAll(collectedLayers)
            session.zombieLayerData.putAll(zombieData)
            session.activeModeId.value = resolveDefaultModeId(collectedLayers)

            // 6. Register TOOLBAR_TOP and CENTER slots
            if (!registerEditorSessionUI(session, kernel, layerRegistry, request.filePath, tabFileName)) {
                editorManager.closeSession(session.sessionId)
                return@registerCapability false
            }

            true
        }

        // -------------------------------------------------------------------
        // changeMode — PUBLIC
        // Allows any plugin to change the active mode of an editor session by
        // session ID or file path.
        // -------------------------------------------------------------------
        kernel.registerCapability<ModeChangeRequest, Boolean>(
            name = "changeMode",
            visibility = CapabilityVisibility.PUBLIC
        ) { req ->
            val session = editorManager.getSessionById(req.instanceId)
                ?: editorManager.getSessionByFilePath(req.instanceId)
                ?: return@registerCapability false
            session.activeModeId.value = req.modeId
            true
        }

        // -------------------------------------------------------------------
        // getAvailableLayers — PROTECTED
        // Returns all registered layer plugins with their metadata.
        // -------------------------------------------------------------------
        kernel.registerCapability<Unit, List<LayerPluginInfo>>(
            name = "getAvailableLayers",
            visibility = CapabilityVisibility.PROTECTED
        ) {
            layerRegistry.getAllLayerPlugins()
        }

        // -------------------------------------------------------------------
        // createDocument — PROTECTED
        // Creates a new editor document with the specified layers.
        // At least one MAIN layer is required. Writes the initial file to disk
        // and registers editor UI slots.
        // -------------------------------------------------------------------
        kernel.registerCapability<CreateDocumentRequest, Boolean>(
            name = "createDocument",
            visibility = CapabilityVisibility.PROTECTED
        ) { request ->
            if (request.layers.isEmpty()) {
                kernel.logE("Cannot create document without any layers")
                return@registerCapability false
            }

            // 1. Resolve all requested plugins
            val resolved = mutableListOf<Pair<String, LayerPlugin>>()
            for (pluginId in request.layers) {
                val plugin = layerRegistry.getPluginByPluginId(pluginId)
                    ?: return@registerCapability false
                resolved.add(pluginId to plugin)
            }

            // 2. Require at least one MAIN layer
            if (resolved.none { it.second.layerType == LayerType.MAIN }) {
                kernel.logE("New document is missing main layer")
                return@registerCapability false
            }

            // 3. Create session first so session.sessionId is available
            val session = editorManager.openSession(
                filePath = request.filePath,
                layers = emptyList(),
            )

            // 4. Create layer instances with default state
            val instances = resolved.map { (pluginId, plugin) ->
                val context = LayerContextImpl(
                    instanceId = session.sessionId,
                    session = session,
                    layerKey = pluginId,
                )
                plugin.createInstance(session.sessionId, context)
            }

            // 5. Populate session
            session.layers.addAll(instances)
            session.activeModeId.value = resolveDefaultModeId(instances)

            // 6. Save initial document to disk
            val saved = editorManager.saveDocument(session.sessionId)
            if (!saved) {
                editorManager.closeSession(session.sessionId)
                return@registerCapability false
            }

            // 7. Register TOOLBAR_TOP and CENTER slots
            if (!registerEditorSessionUI(session, kernel, layerRegistry, request.filePath)) {
                editorManager.closeSession(session.sessionId)
                return@registerCapability false
            }

            true
        }

        // -------------------------------------------------------------------
        // Event subscriptions
        // -------------------------------------------------------------------

        // Tab closed → close the matching editor session
        kernel.subscribe<String>("org.twonote.ui.tab.closed") { tabId ->
            if (tabId.startsWith("editor:")) {
                val filePath = tabId.removePrefix("editor:")
                editorManager.closeSessionByFilePath(filePath)
            }
        }

        // File changed → handle renames and sync-driven updates.
        // "write" events with source != kernel.namespace mean another actor wrote a newer
        // version of the file; reload the open session so the editor reflects the merged content.
        // Events whose source == kernel.namespace come from the editor's own saves — those are ignored here to
        // avoid a reload loop (save → file_changed → reload → save → …).
        kernel.subscribe<FileEvent>("file_changed") { event ->
            when (event.action) {
                "rename" -> {
                    editorManager.handleRename(event.oldPath ?: event.path, event.path)
                }
                "write" -> if (event.source != null && event.source != metadata.namespace) {
                    editorManager.reloadIfOpen(event.path)
                }
            }
        }

        // Plugin unloaded → preserve zombie data for layers from that namespace
        kernel.subscribe<String>("plugin_unloaded") { namespace ->
            editorManager.handlePluginUnload(namespace)
        }
    }
}
