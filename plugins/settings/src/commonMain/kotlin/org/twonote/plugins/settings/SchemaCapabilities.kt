package org.twonote.plugins.settings

import org.twonote.api.CapabilityVisibility
import org.twonote.api.TwoNoteKernel
import org.twonote.api.models.SettingsSchema
import org.twonote.api.extensions.registerCapability

/**
 * Registers schema capabilities that allow plugins to declare their
 * setting definitions and the UI to discover them.
 *
 * Schemas are stored in-memory (registered on plugin load) and are
 * not persisted — plugins must re-register on every startup.
 */
internal suspend fun TwoNoteKernel.registerSchemaCapabilities() {
    val schemas = mutableMapOf<String, SettingsSchema>()

    registerCapability<SettingsSchema, Unit>("registerSchema", CapabilityVisibility.PUBLIC) { schema ->
        schemas[callerNamespace] = schema
    }

    registerCapability<String, SettingsSchema?>("getSchema", CapabilityVisibility.PUBLIC) { namespace ->
        schemas[namespace]
    }

    registerCapability<Unit, List<SettingsSchema>>("listSchemas", CapabilityVisibility.PUBLIC) {
        schemas.values.toList()
    }
}
