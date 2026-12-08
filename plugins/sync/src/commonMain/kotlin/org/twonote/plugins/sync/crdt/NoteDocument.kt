package org.twonote.plugins.sync.crdt

import org.twonote.sync.crdt.YDocWrapper
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import com.benasher44.uuid.uuid4
import org.twonote.plugins.sync.parser.NoteContent
import org.twonote.plugins.sync.parser.PenData
import org.twonote.plugins.sync.parser.PenGroup

private val json = Json { ignoreUnknownKeys = true }

/**
 * High-level CRDT document for a single TwoNote note.
 *
 * Layout inside the [YDocWrapper]:
 * ```
 * YMap("bodyBlocksOrder")    — fractionalIndex:uuid → uuid
 * YText("block_<uuid>")      — text for a single block
 * YMap("penStrokes")         — traceId → raw <trace> XML string
 * YMap("penGroups")          — groupId → JSON-encoded PenGroup { traceIds, transform }
 * YMap("pluginData")         — pluginId → JSON string of the plugin header JsonElement
 * ```
 *
 * Stroke-level CRDT: insertions are idempotent (re-inserting the same traceId
 * is a no-op); deletions propagate tombstones via [YMap.delete].
 */
class NoteDocument(private val ydoc: YDocWrapper = YDocWrapper()) {

    // ── Shared types ────────────────────────────────────────────────────────

    private val bodyBlocksOrder get() = ydoc.getMap("bodyBlocksOrder")

    private data class Block(val frac: String, val id: String, val text: String)
    private fun getBlocks(): List<Block> {
        return bodyBlocksOrder.entries()
            .toList()
            .sortedBy { it.first }
            .map { (frac, id) -> 
                Block(frac, id, ydoc.getText("block_$id").getContent())
            }
    }
    private val penStrokes     get() = ydoc.getMap("penStrokes")
    private val penGroups      get() = ydoc.getMap("penGroups")
    private val pluginDataMap  get() = ydoc.getMap("pluginData")

    // ── CRDT wire format ────────────────────────────────────────────────────

    /**
     * Apply an encoded Yrs v1 update received from the server.
     */
    fun applyUpdate(update: ByteArray) = ydoc.applyUpdate(update)

    /**
     * Encode the document delta since [sinceStateVector] (or the full state
     * if null) as a Yrs v1 update.
     */
    fun encodeUpdate(sinceStateVector: ByteArray? = null): ByteArray =
        ydoc.encodeUpdate(sinceStateVector)

    /** Encode the current state vector for use in the next [encodeUpdate] call. */
    fun encodeStateVector(): ByteArray = ydoc.encodeStateVector()

    // ── Load from NoteContent ───────────────────────────────────────────────

    /**
     * Load a [NoteContent] snapshot into this document.
     *
     * Only strokes / groups / pluginData entries that are not yet present in the
     * CRDT are inserted — existing values are left intact so that concurrent
     * remote edits are not overwritten.
     *
     * **Call this with the parsed content BEFORE computing any delta for upload.**
     */
    fun loadFromContent(content: NoteContent) {
        // Body blocks: Semantic Diff
        // Diff the CRDT line blocks against the file and apply modifications
        // preserving concurrent remote edits in unchanged blocks.
        val oldBlocks = getBlocks()
        val oldLines = oldBlocks.map { it.text }
        val newLines = content.body.split("\n")
        
        if (oldLines != newLines) {
            val diff = myersDiffList(oldLines, newLines)
            
            var oldIdx = 0
            val deletes = mutableListOf<Block>()
            val inserts = mutableListOf<String>()
            var prevFrac: String? = null
            
            fun flush() {
                val pairsCount = minOf(deletes.size, inserts.size)
                
                // Pair replacements (Modify block inline to preserve character merges)
                for (i in 0 until pairsCount) {
                    val block = deletes[i]
                    val newText = inserts[i]
                    val ytext = ydoc.getText("block_${block.id}")
                    if (block.text != newText) {
                        applyDiff(ytext, myersDiff(block.text, newText))
                    }
                    prevFrac = block.frac
                }
                
                // Handle remaining deletes (Line was removed entirely)
                for (i in pairsCount until deletes.size) {
                    val block = deletes[i]
                    bodyBlocksOrder.delete(block.frac)
                }
                
                // Handle remaining inserts (New lines)
                for (i in pairsCount until inserts.size) {
                    val newText = inserts[i]
                    val nextFrac = if (oldIdx < oldBlocks.size) oldBlocks[oldIdx].frac else null
                    val newFrac = FractionalIndex.mid(prevFrac, nextFrac)
                    
                    val newId = uuid4().toString()
                    val key = "$newFrac:$newId"
                    bodyBlocksOrder.set(key, newId)
                    ydoc.getText("block_$newId").insert(0, newText)
                    
                    prevFrac = key
                }
                
                deletes.clear()
                inserts.clear()
            }

            for (op in diff) {
                when (op) {
                    is ListEdit.Equal -> {
                        flush()
                        prevFrac = oldBlocks[oldIdx].frac
                        oldIdx++
                    }
                    is ListEdit.Delete -> {
                        deletes.add(oldBlocks[oldIdx])
                        oldIdx++
                    }
                    is ListEdit.Insert -> {
                        inserts.add(op.item)
                    }
                }
            }
            flush()
        }

        // Pen strokes: insert/update missing traces
        val existingStrokes = penStrokes.entries()
        for ((id, xml) in content.penData.strokes) {
            if (existingStrokes[id] != xml) {
                penStrokes.set(id, xml)
            }
        }
        for (id in existingStrokes.keys) {
            if (!content.penData.strokes.containsKey(id)) {
                penStrokes.delete(id)
            }
        }

        // Pen groups: insert/update missing groups
        val existingGroups = penGroups.entries()
        for ((id, group) in content.penData.groups) {
            val encoded = encodePenGroup(group)
            if (existingGroups[id] != encoded) {
                penGroups.set(id, encoded)
            }
        }
        for (id in existingGroups.keys) {
            if (!content.penData.groups.containsKey(id)) {
                penGroups.delete(id)
            }
        }

        // Plugin data: update all entries
        val existingPlugin = pluginDataMap.entries()
        for ((pluginId, element) in content.pluginData) {
            val jsonStr = element.toString()
            if (existingPlugin[pluginId] != jsonStr) {
                pluginDataMap.set(pluginId, jsonStr)
            }
        }
        
        // Remove plugin data that is no longer in the file
        for (pluginId in existingPlugin.keys) {
            if (pluginId != "org.twonote.pen:pen_active" && !content.pluginData.containsKey(pluginId)) {
                pluginDataMap.delete(pluginId)
            }
        }

        // Store active pen state
        if (content.hasPen) {
            if (existingPlugin["org.twonote.pen:pen_active"] != "true") {
                pluginDataMap.set("org.twonote.pen:pen_active", "true")
            }
        } else {
            if (existingPlugin.containsKey("org.twonote.pen:pen_active")) {
                pluginDataMap.delete("org.twonote.pen:pen_active")
            }
        }
    }

    // ── Extract NoteContent from CRDT ───────────────────────────────────────

    /**
     * Materialise the current CRDT state back into a [NoteContent] that can be
     * passed to [org.twonote.plugins.sync.parser.TwoNoteSerializer].
     */
    fun toNoteContent(): NoteContent {
        val body = getBlocks().joinToString("\n") { it.text }

        val strokes: Map<String, String> = penStrokes.entries()

        val groups: Map<String, PenGroup> = penGroups.entries().mapValues { (_, v) ->
            decodePenGroup(v)
        }

        val entries = pluginDataMap.entries()
        val pluginData = entries
            .filterKeys { it != "org.twonote.pen:pen_active" }
            .mapValues { (_, v) -> json.parseToJsonElement(v) }
        val hasPen = entries.containsKey("org.twonote.pen:pen_active")

        return NoteContent(
            pluginData     = pluginData,
            penData        = PenData(strokes, groups),
            body           = body,
            needsIdRewrite = false,
            hasPen         = hasPen,
        )
    }

    // ── PenGroup codec ──────────────────────────────────────────────────────

    private fun encodePenGroup(g: PenGroup): String =
        """{"traceIds":${g.traceIds.joinToString(",", "[", "]") { "\"$it\"" }},"transform":"${g.transform}","anchorId":"${g.anchorId}","fallbackY":${g.fallbackY}}"""

    private fun decodePenGroup(encoded: String): PenGroup {
        val obj        = json.parseToJsonElement(encoded).jsonObject
        val traceIds   = obj["traceIds"]?.toString()
            ?.removeSurrounding("[", "]")
            ?.split(",")
            ?.map { it.trim().removeSurrounding("\"") }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()
        val transform  = obj["transform"]?.toString()?.removeSurrounding("\"") ?: ""
        val anchorId   = obj["anchorId"]?.toString()?.removeSurrounding("\"") ?: ""
        val fallbackY  = obj["fallbackY"]?.toString()?.toFloatOrNull() ?: 0f
        return PenGroup(traceIds, transform, anchorId, fallbackY)
    }
}
