package org.twonote.sync.crdt

/** Multiplatform wrapper around a Yrs `YText` shared type. */
expect class YTextWrapper {
    fun insert(index: Int, text: String)
    fun delete(index: Int, length: Int)
    fun getContent(): String
    override fun toString(): String
}
