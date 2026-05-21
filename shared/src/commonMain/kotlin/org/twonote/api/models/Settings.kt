package org.twonote.api.models

import kotlinx.serialization.Serializable

/**
 * Determines whether a setting is stored globally (across all workspaces)
 * or scoped to the current workspace.
 */
@Serializable
enum class SettingScope {
    GLOBAL,
    WORKSPACE
}

/**
 * The primitive type of a setting value, used by the schema system
 * to validate and render the correct UI control.
 */
@Serializable
enum class SettingType {
    STRING,
    BOOLEAN,
    INTEGER,
    ENUM
}

/**
 * The kind of UI control to render for a setting in the settings panel.
 */
@Serializable
enum class UIHint {
    TEXT_FIELD,
    TOGGLE,
    DROPDOWN,
    SLIDER
}

/**
 * Describes a single setting entry in a plugin's schema.
 *
 * @property key The setting key used at runtime to get/set the value.
 * @property type The expected value type.
 * @property description Human-readable description shown in the UI.
 * @property uiHint The preferred UI control type.
 * @property defaultValue Optional default value serialized as a string.
 * @property options Allowed values for [ENUM] settings.
 * @property minimum Minimum value for numeric settings.
 * @property maximum Maximum value for numeric settings.
 */
@Serializable
data class SchemaEntry(
    val key: String,
    val type: SettingType,
    val description: String = "",
    val uiHint: UIHint = UIHint.TEXT_FIELD,
    val defaultValue: String? = null,
    val options: List<String>? = null,
    val minimum: Int? = null,
    val maximum: Int? = null,
)

/**
 * A complete settings schema registered by a plugin.
 *
 * @property pluginNamespace The namespace of the plugin that owns these settings.
 * @property entries The list of setting definitions.
 */
@Serializable
data class SettingsSchema(
    val pluginNamespace: String,
    val entries: List<SchemaEntry>,
)

// Capability input types (not serialized — used for in-memory kernel routing)

/**
 * Request payload for reading or deleting a namespaced setting.
 *
 * @property key The setting key within the caller's namespace.
 * @property scope Whether to read from global or workspace storage.
 */
data class SettingRequest(
    val key: String,
    val scope: SettingScope = SettingScope.GLOBAL,
)

/**
 * Request payload for writing a namespaced setting.
 *
 * @property key The setting key within the caller's namespace.
 * @property value The value to store (String, Boolean, Number, or null).
 * @property scope Whether to write to global or workspace storage.
 */
data class SettingWrite(
    val key: String,
    val value: Any?,
    val scope: SettingScope = SettingScope.GLOBAL,
)

/**
 * Request payload for reading or deleting another namespace's setting
 * (requires PROTECTED capability).
 *
 * @property namespace The target plugin namespace.
 * @property key The setting key within that namespace.
 * @property scope Whether to read from global or workspace storage.
 */
data class AbsoluteSettingRequest(
    val namespace: String,
    val key: String,
    val scope: SettingScope = SettingScope.GLOBAL,
)

/**
 * Request payload for writing to another namespace's setting
 * (requires PROTECTED capability).
 *
 * @property namespace The target plugin namespace.
 * @property key The setting key within that namespace.
 * @property value The value to store.
 * @property scope Whether to write to global or workspace storage.
 */
data class AbsoluteSettingWrite(
    val namespace: String,
    val key: String,
    val value: Any?,
    val scope: SettingScope = SettingScope.GLOBAL,
)

/**
 * Request payload for reading or deleting a secret.
 *
 * Secrets are always auto-namespaced to the caller and
 * stored encrypted with AES-256-GCM.
 *
 * @property key The secret key within the caller's namespace.
 */
data class SecretRequest(
    val key: String,
)

/**
 * Request payload for writing a secret.
 *
 * The value is serialized to JSON, encrypted with AES-256-GCM,
 * and stored in the global secrets file.
 *
 * @property key The secret key within the caller's namespace.
 * @property value The value to encrypt and store.
 */
data class SecretWrite(
    val key: String,
    val value: Any?,
)
