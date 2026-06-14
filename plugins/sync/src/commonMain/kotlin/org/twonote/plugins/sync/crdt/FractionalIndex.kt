package org.twonote.plugins.sync.crdt

object FractionalIndex {
    private const val MIN_CHAR = '!'
    private const val MAX_CHAR = '~'

    fun mid(prev: String?, next: String?): String {
        val p = prev ?: ""
        val n = next ?: ""
        
        if (p.isNotEmpty() && n.isNotEmpty() && p >= n) {
            // Should not happen if blocks are sorted, but just in case
            return p + "a" 
        }
        
        var i = 0
        val result = StringBuilder()
        var diverged = false
        while (true) {
            val pChar = if (i < p.length) p[i] else MIN_CHAR
            val nChar = if (!diverged && i < n.length) n[i] else MAX_CHAR
            
            if (pChar == nChar) {
                result.append(pChar)
                i++
                continue
            }
            
            val pCode = pChar.code
            val nCode = nChar.code
            
            if (nCode - pCode > 1) {
                val midChar = (pCode + (nCode - pCode) / 2).toChar()
                result.append(midChar)
                return result.toString()
            } else {
                result.append(pChar)
                diverged = true
                i++
            }
        }
    }
}
