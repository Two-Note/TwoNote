package org.twonote.plugins.sync.crdt

import org.twonote.sync.crdt.YTextWrapper

/**
 * A single edit operation produced by [myersDiff].
 *
 * All text values contain only complete Unicode code points — surrogate pairs are
 * never split across operations.  [codePointLength] gives the number of Unicode
 * scalars, which is the unit Yrs uses for text positions.
 */
internal sealed class TextEdit {
    /** Characters present in both old and new at this position — no CRDT op needed. */
    data class Equal(val text: String) : TextEdit()

    /** Characters that must be inserted into the CRDT at the current position. */
    data class Insert(val text: String) : TextEdit()

    /** Characters that must be deleted from the CRDT at the current position. */
    data class Delete(val text: String) : TextEdit()
}

/**
 * Number of Unicode scalar values (code points) in this string.
 *
 * Differs from [String.length] for supplementary characters (emoji, some CJK
 * extension chars) which are encoded as surrogate pairs in Kotlin/JVM UTF-16 but
 * count as a single position in Yrs (which uses u32 Unicode scalar indices).
 */
internal fun String.codePointLength(): Int {
    var count = 0
    var i = 0
    while (i < length) {
        count++
        if (i + 1 < length && this[i].isHighSurrogate() && this[i + 1].isLowSurrogate()) {
            i += 2
        } else {
            i++
        }
    }
    return count
}

/**
 * Splits this string into a list where each element is exactly one Unicode code
 * point represented as a [String] (1 [Char] for BMP characters, 2 [Char]s for
 * supplementary characters encoded as a surrogate pair).
 *
 * This is the unit the Myers diff algorithm operates on, ensuring surrogate pairs
 * are never split across edit operations.
 */
private fun String.toCodePointList(): List<String> {
    val list = ArrayList<String>(length)
    var i = 0
    while (i < length) {
        if (i + 1 < length && this[i].isHighSurrogate() && this[i + 1].isLowSurrogate()) {
            list.add(substring(i, i + 2))
            i += 2
        } else {
            list.add(this[i].toString())
            i++
        }
    }
    return list
}

/**
 * Myers shortest-edit-script diff between two strings.
 *
 * Returns a sequence of [TextEdit] operations that transforms [a] into [b].
 * The sequence is minimal in the number of inserted/deleted Unicode code points.
 *
 * All operations are code-point-aligned: surrogate pairs are never split, so
 * every [TextEdit.text] value is a valid Unicode string and every position passed
 * to Yrs is a correct Unicode scalar index.
 *
 * Time:  O((n+m)*d)  where n, m are code-point lengths and d = edit distance
 * Space: O((n+m)*d)  for the trace used during backtracking
 */
internal fun myersDiff(a: String, b: String): List<TextEdit> {
    if (a == b) return if (a.isEmpty()) emptyList() else listOf(TextEdit.Equal(a))

    val acp = a.toCodePointList()
    val bcp = b.toCodePointList()
    val n   = acp.size
    val m   = bcp.size

    if (n == 0) return listOf(TextEdit.Insert(b))
    if (m == 0) return listOf(TextEdit.Delete(a))

    val max    = n + m
    val offset = max                        // shift so v[k + offset] works for negative k
    val v      = IntArray(2 * max + 1)
    val trace  = ArrayList<IntArray>(max + 1)

    var endD = max

    // ── Forward pass: find edit distance and record v at each step ──────────
    outer@ for (d in 0..max) {
        trace.add(v.copyOf())
        for (k in -d..d step 2) {
            // Decide whether to move right (delete from a) or down (insert from b).
            var x: Int = if (k == -d || (k != d && v[k - 1 + offset] < v[k + 1 + offset])) {
                v[k + 1 + offset]          // down → insert
            } else {
                v[k - 1 + offset] + 1     // right → delete
            }
            var y = x - k
            // Extend along matching diagonal (compare full code-point strings).
            while (x < n && y < m && acp[x] == bcp[y]) { x++; y++ }
            v[k + offset] = x
            if (x >= n && y >= m) { endD = d; break@outer }
        }
    }

    // ── Backtrack: reconstruct the edit script ───────────────────────────────
    val ops = ArrayDeque<TextEdit>()
    var x = n
    var y = m

    for (d in endD downTo 1) {
        val vd = trace[d]
        val k  = x - y

        // Same condition as the forward pass to determine the move direction.
        val prevK: Int = if (k == -d || (k != d && vd[k - 1 + offset] < vd[k + 1 + offset])) {
            k + 1   // came from a down-move (insert)
        } else {
            k - 1   // came from a right-move (delete)
        }

        val prevX = vd[prevK + offset]
        val prevY = prevX - prevK

        if (prevK > k) {
            // prevK = k+1 → came via down-move (y increased) → INSERT from b
            val diagStart = prevX
            if (x > diagStart) ops.addFirst(TextEdit.Equal(acp.subList(diagStart, x).joinToString("")))
            ops.addFirst(TextEdit.Insert(bcp[prevY]))
        } else {
            // prevK = k-1 → came via right-move (x increased) → DELETE from a
            val diagStart = prevX + 1
            if (x > diagStart) ops.addFirst(TextEdit.Equal(acp.subList(diagStart, x).joinToString("")))
            ops.addFirst(TextEdit.Delete(acp[prevX]))
        }

        x = prevX
        y = prevY
    }

    // Any remaining prefix where a and b match.
    if (x > 0) ops.addFirst(TextEdit.Equal(acp.subList(0, x).joinToString("")))

    return ops.toList()
}

/**
 * Apply a diff produced by [myersDiff] to a live [YTextWrapper] in-place.
 *
 * Operations are applied front-to-back; [pos] tracks the logical cursor in the
 * (mutating) CRDT text, measured in Unicode scalar values to match Yrs' u32 index:
 *  - Equal:  advance cursor by code-point count, no CRDT op.
 *  - Delete: delete [codePointLength] scalars at cursor; cursor stays.
 *  - Insert: insert text at cursor; advance cursor by code-point count.
 */
internal fun applyDiff(yText: YTextWrapper, edits: List<TextEdit>) {
    var pos = 0
    for (edit in edits) {
        when (edit) {
            is TextEdit.Equal  -> pos += edit.text.codePointLength()
            is TextEdit.Delete -> yText.delete(pos, edit.text.codePointLength())
            is TextEdit.Insert -> { yText.insert(pos, edit.text); pos += edit.text.codePointLength() }
        }
    }
}
