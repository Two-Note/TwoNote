package org.twonote.plugins.editor

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import kotlinx.coroutines.*
import kotlinx.serialization.KSerializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import okio.Path.Companion.toPath
import org.twonote.api.TwoNoteKernel
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.FileOperation
import org.twonote.api.models.FileWriteRequest
import org.twonote.plugins.editor.models.EditorDocument
import org.twonote.plugins.editor.models.FrontmatterData
import org.twonote.plugins.editor.models.FrontmatterLayer
import org.twonote.plugins.editor.models.FrontmatterMeta
import org.twonote.plugins.editor.models.LayerInstance
import org.twonote.plugins.editor.models.LayerPlugin
import org.twonote.api.models.LayerType

/**
 * Session orchestrator for the editor plugin.
 *
 * Manages the lifecycle of [EditorSession] instances (open/close/rename/plugin-unload)
 * and provides file I/O orchestration via [TwoNoteKernel].
 *
 * Mode tracking is on [EditorSession.activeModeId], NOT on EditorManager.
 * Layer state serialization uses [LayerPlugin.stateSerializer] from the [LayerRegistry].
 *
 * @property kernel The application kernel used for RPC communication with IO plugin.
 * @property layerRegistry The registry of layer plugins, used for state serialization.
 */
class EditorManager(
    private val kernel: TwoNoteKernel,
    private val layerRegistry: LayerRegistry,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val openSessions = mutableStateMapOf<String, EditorSession>()
    private val json = Json { ignoreUnknownKeys = true }

    // -----------------------------------------------------------------------
    // Session orchestration
    // -----------------------------------------------------------------------

    /**
     * Creates and registers a new [EditorSession] for the given [filePath].
     *
     * @param filePath Path to the file being edited.
     * @param layers Initial list of [LayerInstance] for this session.
     * @param scope Optional [CoroutineScope] for the session; defaults to
     *              [Dispatchers.Default]. Test code may pass a test dispatcher
     *              scope for virtual-time control.
     * @return The newly created [EditorSession] with auto-save wired up.
     */
    fun openSession(
        filePath: String,
        layers: List<LayerInstance<*>>,
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    ): EditorSession {
        val session = EditorSession(
            filePath = filePath,
            layers = mutableStateListOf(*layers.toTypedArray()),
            editorManager = this,
            kernel = kernel,
            scope = scope,
        )
        session.setupAutoSave()
        openSessions[session.sessionId] = session
        return session
    }

    /**
     * Flushes a final save for [sessionId], removes it from [openSessions], and closes it.
     */
    fun closeSession(sessionId: String) {
        val session = openSessions.remove(sessionId) ?: return
        scope.launch {
            try {
                saveSession(session)
            } finally {
                session.close()
            }
        }
    }

    /** Closes the session editing [filePath], if any. */
    fun closeSessionByFilePath(filePath: String) {
        val session = getSessionByFilePath(filePath) ?: return
        closeSession(session.sessionId)
    }

    /** Returns the session with the given [sessionId], or `null` if not found. */
    fun getSessionById(sessionId: String): EditorSession? = openSessions[sessionId]

    /** Returns the session editing the given [filePath], or `null` if not found. */
    fun getSessionByFilePath(filePath: String): EditorSession? =
        openSessions.values.find { it.filePath == filePath }

    // -----------------------------------------------------------------------
    // File rename handling
    // -----------------------------------------------------------------------

    /**
     * Handles file rename events.
     *
     * When [oldPath] equals [newPath] (FileEvent carries only the new path), sessions
     * are matched by filename (the last segment after '/'). Otherwise, sessions are
     * matched directly by [oldPath].
     *
     * Updates the session's [EditorSession.filePath], notifies all layers via
     * [LayerInstance.onFilePathChanged], and sends a tab update to the UI plugin
     * so the tab bar reflects the new filename.
     */
    fun handleRename(oldPath: String, newPath: String) {
        // When the IO plugin publishes a rename event, it only carries the new path.
        // Match by filename: find a session whose path ends with the same filename
        // but has a different full path (the old path that was renamed on disk).
        val session = if (oldPath == newPath) {
            openSessions.values.find { session ->
                session.filePath.substringAfterLast('/') == newPath.substringAfterLast('/')
                    && session.filePath != newPath
            }
        } else {
            openSessions.values.find { it.filePath == oldPath }
        } ?: return

        val oldSessionPath = session.filePath
        session.filePath = newPath

        // Notify all layers of the path change
        session.layers.forEach { instance ->
            runCatching { instance.onFilePathChanged(newPath) }
        }

        // Update the UI tab display (tab bar title, tooltip, etc.)
        scope.launch {
            kernel.sendRequest<Unit>(
                targetNamespace = "org.twonote.ui",
                action = "updateTab",
                payload = mapOf(
                    "oldTabId" to "editor:${oldSessionPath}",
                    "newTabId" to "editor:${newPath}",
                    "newTitle" to newPath.substringAfterLast('/'),
                )
            )
        }
    }

    // -----------------------------------------------------------------------
    // Plugin unload handling (zombie data preservation)
    // -----------------------------------------------------------------------

    /**
     * Handles unloading of all layers associated with the given [namespace].
     *
     * For each affected layer, the current state is serialized and preserved in
     * the session's [EditorSession.zombieLayerData] map. The layer instance is then
     * disposed and removed from the session.
     *
     * This function launches the work on the [scope] and returns immediately.
     * The caller should not depend on synchronous completion.
     */
    fun handlePluginUnload(namespace: String) {
        scope.launch {
            openSessions.values.forEach { session ->
                val toRemove = mutableListOf<LayerInstance<*>>()
                val zombieData = mutableMapOf<String, String>()
                session.layers.forEach { instance ->
                    if (instance.pluginId.startsWith("$namespace:")) {
                        // Serialize current state via the plugin's stateSerializer
                        val plugin = layerRegistry.getPluginByPluginId(instance.pluginId)
                        if (plugin != null) {
                            @Suppress("UNCHECKED_CAST")
                            /* stateSerializer was provided by the same LayerPlugin that created
                               this instance, so it matches the instance's type parameter T. */
                            val serializer = plugin.stateSerializer as KSerializer<Any>
                            val stateStr = json.encodeToString(serializer, instance.state)
                            zombieData[instance.pluginId] = stateStr
                        } else {
                            zombieData[instance.pluginId] = instance.state.toString()
                        }
                        toRemove.add(instance)
                    }
                }
                toRemove.forEach { instance ->
                    runCatching { instance.onDispose() }
                    session.layers.remove(instance)
                }
                session.zombieLayerData.putAll(zombieData)
            }
        }
    }

    // -----------------------------------------------------------------------
    // Path sanitization (defense in depth)
    // -----------------------------------------------------------------------

    /**
     * Basic path sanitization to prevent directory traversal and absolute path
     * injection. The IO plugin provides the primary sandbox; this is a
     * defense-in-depth measure.
     *
     * Rejects:
     * - Empty or blank paths
     * - Absolute paths (starting with `/`)
     * - Paths containing parent-directory segments (`..`)
     * - Paths containing null bytes (`\0`)
     */
    private fun sanitizePath(filePath: String): Boolean {
        if (filePath.isBlank() || filePath.contains("\u0000")) return false
        return try {
            val path = filePath.toPath()
            !path.isAbsolute && path.normalized() == path
        } catch (_: Exception) {
            false
        }
    }

    // -----------------------------------------------------------------------
    // Save/load orchestration
    // -----------------------------------------------------------------------

    /**
     * Loads and parses a document from the given [filePath].
     *
     * Reads the file content via the IO plugin's `workspace.read` capability,
     * then parses it using [FrontmatterParser.parse].
     *
     * @param filePath The path to the file to load.
     * @return An [EditorDocument] containing the parsed frontmatter and body.
     *         On failure (e.g., file not found, parse error), returns a default
     *         [EditorDocument] with an empty plugin namespace and empty body.
     * @throws IllegalArgumentException If the file path is invalid or detected as malicious.
     */
    suspend fun loadDocument(filePath: String): EditorDocument {
        require(sanitizePath(filePath)) { "Invalid or malicious file path rejected: $filePath" }
        return try {
            val result = kernel.sendRequest<String>(
                targetNamespace = "org.twonote.io", action = "workspace.read", payload = FileOperation(filePath)
            )
            result.map { content ->
                FrontmatterParser.parse(content)
            }.getOrElse {
                EditorDocument(
                    frontmatter = FrontmatterData(
                        layers = mapOf("MAIN" to FrontmatterLayer(plugin = ""))
                    ), body = ""
                )
            }
        } catch (e: Exception) {
            EditorDocument(
                frontmatter = FrontmatterData(
                    layers = mapOf("MAIN" to FrontmatterLayer(plugin = ""))
                ), body = ""
            )
        }
    }

    /**
     * Saves the document for the session identified by [sessionId].
     *
     * Orchestrates the full save pipeline:
     * 1. Serialize each layer's state via [LayerPlugin.stateSerializer]
     * 2. Assemble [FrontmatterData] with a layers map keyed by pluginId (v2 schema)
     * 3. Serialize the full document via [FrontmatterParser.serialize]
     * 4. Write the result to disk via the IO plugin's `workspace.write`
     *
     * The MAIN layer's serialized output becomes the document body. BACKGROUND
     * and OVERLAY layer data is stored in the frontmatter's `data.content`.
     *
     * @param sessionId The session ID of the document to save.
     * @return `true` if the save succeeded, `false` otherwise.
     */
    /**
     * Serializes the current in-memory state of [sessionId] to the on-disk format.
     * Returns null if the session does not exist or serialization fails.
     * Does NOT write to disk.
     */
    suspend fun serializeDocument(sessionId: String): String? {
        val session = openSessions[sessionId] ?: return null
        return serializeSession(session)
    }

    private suspend fun serializeSession(session: EditorSession): String? {
        val mainInstance = session.layers.find { it.layerType == LayerType.MAIN } ?: return null

        val body = mainInstance.state.toString()

        val fmLayers = mutableMapOf<String, FrontmatterLayer>()
        for (instance in session.layers) {
            if (instance.layerType == LayerType.MAIN) continue
            val content = mapOf("content" to serializeLayerState(instance))
            fmLayers[instance.pluginId] = FrontmatterLayer(plugin = instance.pluginId, data = content)
        }

        for ((pluginId, serializedState) in session.zombieLayerData) {
            if (pluginId !in fmLayers) {
                fmLayers[pluginId] = FrontmatterLayer(
                    plugin = pluginId,
                    data = mapOf("content" to json.parseToJsonElement(serializedState))
                )
            }
        }

        val frontmatter = FrontmatterData(layers = fmLayers)
        val meta = FrontmatterMeta(main_layer = mainInstance.pluginId)
        val document = EditorDocument(frontmatter = frontmatter, body = body, meta = meta)
        return try { FrontmatterParser.serialize(document) } catch (_: Exception) { null }
    }

    suspend fun saveDocument(sessionId: String): Boolean {
        val session = openSessions[sessionId] ?: return false
        return saveSession(session)
    }

    private suspend fun saveSession(session: EditorSession): Boolean {
        if (!sanitizePath(session.filePath)) return false

        val serializedContent = serializeSession(session) ?: return false

        return try {
            val writeResult = kernel.sendRequest<Unit>(
                targetNamespace = "org.twonote.io",
                action = "workspace.write",
                payload = FileWriteRequest(session.filePath, serializedContent)
            )
            writeResult.isSuccess
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Returns the current in-memory serialized content for the session open at [filePath],
     * or null if no session is open for that path.
     *
     * Unlike [saveDocument] this does NOT write to disk — it is used by the sync engine
     * to read the authoritative (possibly unsaved) editor content so that in-flight edits
     * are included in CRDT diffs and server pushes without waiting for the auto-save debounce.
     */
    suspend fun getContentIfOpen(filePath: String): String? {
        val session = openSessions.values.find { it.filePath == filePath } ?: return null
        return serializeDocument(session.sessionId)
    }

    /**
     * Serializes a [LayerInstance]'s state using its plugin's [LayerPlugin.stateSerializer].
     *
     * Falls back to [LayerInstance.state.toString] if the plugin cannot be found
     * or serialization fails.
     */
    private suspend fun serializeLayerState(instance: LayerInstance<*>): JsonElement {
        val plugin = layerRegistry.getPluginByPluginId(instance.pluginId)
            ?: return JsonPrimitive(instance.state.toString())
        return try {
            @Suppress("UNCHECKED_CAST")
            /* stateSerializer was provided by the same LayerPlugin that created
               this instance, so it matches the instance's type parameter T. */
            val serializer = plugin.stateSerializer as KSerializer<Any>
            json.encodeToJsonElement(serializer, instance.state)
        } catch (e: Exception) {
            JsonPrimitive(instance.state.toString())
        }
    }

    /**
     * Reloads the MAIN layer content from disk for any session currently open at [filePath].
     *
     * Called when an external write (e.g. from the sync plugin) updates a file that the editor
     * has open. Does nothing if no session is open for that path.
     */
    fun reloadIfOpen(filePath: String) {
        val session = openSessions.values.find { it.filePath == filePath } ?: return
        scope.launch {
            val document = loadDocument(filePath)
            
            val fmMap = mutableMapOf<String, FrontmatterLayer>()
            for ((key, fmLayer) in document.frontmatter.layers) {
                if (key == "twonote:meta") continue
                val actualPluginId = if (fmLayer.plugin.isNotBlank()) fmLayer.plugin else key
                fmMap[actualPluginId] = fmLayer
            }

            for (instance in session.layers) {
                if (instance.layerType == LayerType.MAIN) {
                    // Main layer body from document.body
                    instance.restoreStateFromDecoded(document.body)
                } else {
                    // Background/overlay from frontmatter data
                    val contentElement = fmMap[instance.pluginId]?.data?.get("content")
                    val plugin = layerRegistry.getPluginByPluginId(instance.pluginId)
                    if (plugin != null) {
                        if (contentElement != null) {
                            try {
                                @Suppress("UNCHECKED_CAST")
                                val serializer = plugin.stateSerializer as KSerializer<Any>
                                val decoded = json.decodeFromJsonElement(serializer, contentElement)
                                instance.restoreStateFromDecoded(decoded)
                            } catch (e: Exception) {
                                // Ignore decode error
                            }
                        } else {
                            // Layer is no longer in the file (e.g. all strokes deleted or layer removed)
                            instance.restoreStateFromDecoded(plugin.defaultState())
                        }
                    }
                }
            }
        }
    }
}
