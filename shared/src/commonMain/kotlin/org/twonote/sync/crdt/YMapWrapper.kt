package org.twonote.sync.crdt

/** Multiplatform wrapper around a Yrs `YMap` shared type. */
expect class YMapWrapper {
    fun set(key: String, value: String)
    fun delete(key: String)
    fun get(key: String): String?
    fun entries(): Map<String, String>
}
