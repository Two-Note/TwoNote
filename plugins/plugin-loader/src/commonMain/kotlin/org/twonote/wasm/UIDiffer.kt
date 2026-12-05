package org.twonote.wasm

sealed class UIDiff {
    data class Create(val component: UIDescriptor) : UIDiff()
    data class Update(val id: String, val changes: Map<String, Any>) : UIDiff()
    data class Delete(val id: String) : UIDiff()
}

object UIDiffer {
    fun diff(oldDescriptor: UIDescriptor?, newDescriptor: UIDescriptor): List<UIDiff> {
        if (oldDescriptor == null) {
            return listOf(UIDiff.Create(newDescriptor))
        }

        val diffs = mutableListOf<UIDiff>()
        diffComponent(oldDescriptor, newDescriptor, diffs)
        return diffs
    }

    private fun diffComponent(old: UIDescriptor, new: UIDescriptor, diffs: MutableList<UIDiff>) {
        if (old.id != new.id) {
            diffs.add(UIDiff.Create(new))
            return
        }

        when {
            old is UIDescriptor.Button && new is UIDescriptor.Button ->
                diffButton(old, new, diffs)
            old is UIDescriptor.Text && new is UIDescriptor.Text ->
                diffText(old, new, diffs)
            old is UIDescriptor.Input && new is UIDescriptor.Input ->
                diffInput(old, new, diffs)
            old is UIDescriptor.Column && new is UIDescriptor.Column ->
                diffContainer(old.children, new.children, diffs, old.id)
            old is UIDescriptor.Row && new is UIDescriptor.Row ->
                diffContainer(old.children, new.children, diffs, old.id)
            else -> diffs.add(UIDiff.Create(new))
        }
    }

    private fun diffButton(old: UIDescriptor.Button, new: UIDescriptor.Button, diffs: MutableList<UIDiff>) {
        val changes = mutableMapOf<String, Any>()
        if (old.label != new.label) changes["label"] = new.label
        if (old.enabled != new.enabled) changes["enabled"] = new.enabled
        if (old.actionId != new.actionId) changes["actionId"] = new.actionId ?: ""
        if (changes.isNotEmpty()) diffs.add(UIDiff.Update(old.id, changes))
    }

    private fun diffText(old: UIDescriptor.Text, new: UIDescriptor.Text, diffs: MutableList<UIDiff>) {
        val changes = mutableMapOf<String, Any>()
        if (old.content != new.content) changes["content"] = new.content
        if (old.bold != new.bold) changes["bold"] = new.bold
        if (changes.isNotEmpty()) diffs.add(UIDiff.Update(old.id, changes))
    }

    private fun diffInput(old: UIDescriptor.Input, new: UIDescriptor.Input, diffs: MutableList<UIDiff>) {
        val changes = mutableMapOf<String, Any>()
        if (old.value != new.value) changes["value"] = new.value
        if (old.placeholder != new.placeholder) changes["placeholder"] = new.placeholder
        if (old.onChangeActionId != new.onChangeActionId) changes["onChangeActionId"] = new.onChangeActionId ?: ""
        if (changes.isNotEmpty()) diffs.add(UIDiff.Update(old.id, changes))
    }

    private fun diffContainer(
        oldChildren: List<UIDescriptor>,
        newChildren: List<UIDescriptor>,
        diffs: MutableList<UIDiff>,
        parentId: String
    ) {
        val oldMap = oldChildren.associateBy { it.id }
        val newMap = newChildren.associateBy { it.id }

        val oldIds = oldMap.keys
        val newIds = newMap.keys

        for (newId in newIds) {
            val newChild = newMap[newId]!!
            val oldChild = oldMap[newId]
            if (oldChild == null) {
                diffs.add(UIDiff.Create(newChild))
            } else {
                diffComponent(oldChild, newChild, diffs)
            }
        }

        for (oldId in oldIds) {
            if (oldId !in newIds) {
                diffs.add(UIDiff.Delete(oldId))
            }
        }
    }
}
