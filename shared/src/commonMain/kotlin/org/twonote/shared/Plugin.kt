package org.twonote.shared

interface Plugin {
    val metadata: PluginMeta;

    suspend fun load(kernel: TwoNoteKernel);
    fun unload() {};
    fun suspend() {};
    fun resume() {};
}