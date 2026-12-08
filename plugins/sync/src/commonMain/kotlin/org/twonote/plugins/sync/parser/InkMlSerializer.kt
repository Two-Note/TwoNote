package org.twonote.plugins.sync.parser

/**
 * Reconstructs an InkML XML string from [PenData] and base64-encodes it.
 *
 * - Grouped strokes are emitted inside `<traceGroup id="..." transform="...">` elements
 *   as `<traceView traceDataRef="..."/>` references, followed by the raw `<trace>` elements.
 * - Ungrouped strokes (not referenced by any group) are emitted as top-level `<trace>` elements.
 */
object InkMlSerializer {

    fun serialize(penData: PenData): String {
        val xml = buildInkMl(penData)
        return encodeBase64(xml)
    }

    internal fun buildInkMl(penData: PenData): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.append("\n")
        sb.append("""<ink xmlns="http://www.w3.org/2003/InkML">""")
        sb.append("\n")

        // Determine which trace ids are in at least one group
        val groupedIds = penData.groups.values.flatMap { it.traceIds }.toSet()

        // Emit traceGroup elements
        for ((groupId, group) in penData.groups) {
            val transformAttr = if (group.transform.isNotEmpty())
                """ transform="${group.transform}""""
            else ""
            val anchorAttr = if (group.anchorId.isNotEmpty())
                """ anchorId="${group.anchorId}""""
            else ""
            val fallbackAttr = if (group.fallbackY != 0f || group.anchorId.isNotEmpty())
                """ fallbackY="${group.fallbackY}""""
            else ""
            sb.append("""  <traceGroup id="$groupId"$transformAttr$anchorAttr$fallbackAttr>""")
            sb.append("\n")
            for (traceId in group.traceIds) {
                sb.append("""    <traceView traceDataRef="$traceId"/>""")
                sb.append("\n")
            }
            sb.append("  </traceGroup>\n")

            // Emit the actual <trace> elements inside the group block for consumers
            // that don't follow refs, but still emit them ungrouped below as well.
            // Per spec, traces live at top level; refs point there.
        }

        // Emit all traces — grouped and ungrouped — at top level
        for ((_, traceXml) in penData.strokes) {
            sb.append("  ")
            sb.append(traceXml)
            sb.append("\n")
        }

        sb.append("</ink>")
        return sb.toString()
    }
}
