package org.twonote.api.extensions

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.twonote.api.TwoNoteKernel
import org.twonote.api.models.SecretRequest
import org.twonote.api.models.SecretWrite
import org.twonote.api.models.SettingChangeEvent
import org.twonote.api.models.SettingRequest
import org.twonote.api.models.SettingScope
import org.twonote.api.models.SettingWrite
import org.twonote.api.models.SettingsSchema

/**
 * Reads a setting for the calling plugin's namespace.
 *
 * @param key The setting key.
 * @param scope Global or workspace-scoped storage.
 * @return The stored value, or null if not set.
 */
suspend inline fun TwoNoteKernel.getSetting(key: String, scope: SettingScope = SettingScope.GLOBAL): Result<Any?> {
    return sendRequest(
        targetNamespace = "org.twonote.settings",
        action = "get",
        payload = SettingRequest(key, scope),
    )
}

/**
 * Reads a setting, falling back to [default] if the key is not set.
 *
 * @param key The setting key.
 * @param default The value to return if the setting doesn't exist.
 * @param scope Global or workspace-scoped storage.
 * @return The stored value, or [default] if not set.
 */
suspend inline fun TwoNoteKernel.getSettingOrDefault(key: String, default: Any?, scope: SettingScope = SettingScope.GLOBAL): Any? {
    val result = sendRequest<Any>(
        targetNamespace = "org.twonote.settings",
        action = "get",
        payload = SettingRequest(key, scope),
    )
    return result.getOrNull() ?: default
}

/**
 * Writes a setting for the calling plugin's namespace.
 *
 * @param key The setting key.
 * @param value The value to store (String, Boolean, Number, or null).
 * @param scope Global or workspace-scoped storage.
 */
suspend inline fun TwoNoteKernel.setSetting(key: String, value: Any?, scope: SettingScope = SettingScope.GLOBAL): Result<Unit> {
    return sendRequest(
        targetNamespace = "org.twonote.settings",
        action = "set",
        payload = SettingWrite(key, value, scope),
    )
}

/**
 * Deletes a setting for the calling plugin's namespace.
 *
 * @param key The setting key to remove.
 * @param scope Global or workspace-scoped storage.
 */
suspend inline fun TwoNoteKernel.deleteSetting(key: String, scope: SettingScope = SettingScope.GLOBAL): Result<Unit> {
    return sendRequest(
        targetNamespace = "org.twonote.settings",
        action = "delete",
        payload = SettingRequest(key, scope),
    )
}

/**
 * Reads a decrypted secret for the calling plugin's namespace.
 *
 * @param key The secret key.
 * @return The decrypted value, or null if not set.
 */
suspend inline fun <reified T : Any>TwoNoteKernel.getSecret(key: String): Result<T> {
    return sendRequest(
        targetNamespace = "org.twonote.settings",
        action = "secrets.get",
        payload = SecretRequest(key),
    )
}



/**
 * Encrypts and stores a secret for the calling plugin's namespace.
 *
 * The value is serialized to JSON, encrypted with AES-256-GCM, and
 * persisted to the global secrets file.
 *
 * @param key The secret key.
 * @param value The value to encrypt and store.
 */
suspend inline fun TwoNoteKernel.setSecret(key: String, value: Any?): Result<Unit> {
    return sendRequest(
        targetNamespace = "org.twonote.settings",
        action = "secrets.set",
        payload = SecretWrite(key, value),
    )
}

/**
 * Deletes a secret for the calling plugin's namespace.
 *
 * @param key The secret key to remove.
 */
suspend inline fun TwoNoteKernel.deleteSecret(key: String): Result<Unit> {
    return sendRequest(
        targetNamespace = "org.twonote.settings",
        action = "secrets.delete",
        payload = SecretRequest(key),
    )
}

/**
 * Registers a settings schema for the calling plugin's namespace.
 *
 * Call this during plugin load to declare setting definitions
 * that the settings UI will use to render the appropriate controls.
 *
 * @param schema The schema describing the plugin's settings.
 */
suspend inline fun TwoNoteKernel.registerSettingSchema(schema: SettingsSchema): Result<Unit> {
    return sendRequest(
        targetNamespace = "org.twonote.settings",
        action = "registerSchema",
        payload = schema,
    )
}

/**
 * Reads the settings schema for a specific plugin namespace.
 *
 * @param namespace The plugin namespace to query.
 * @return The schema, or null if the plugin hasn't registered one.
 */
suspend inline fun TwoNoteKernel.getSettingSchema(namespace: String): Result<SettingsSchema?> {
    return sendRequest(
        targetNamespace = "org.twonote.settings",
        action = "getSchema",
        payload = namespace,
    )
}

/**
 * Lists all registered settings schemas across all plugins.
 *
 * Used by the settings UI to dynamically build the settings panel.
 *
 * @return All registered schemas.
 */
suspend inline fun TwoNoteKernel.listSettingSchemas(): Result<List<SettingsSchema>> {
    return sendRequest(
        targetNamespace = "org.twonote.settings",
        action = "listSchemas",
        payload = Unit,
    )
}

/**
 * Converts an event value to the target type T, handling String-to-primitive conversions.
 */
@PublishedApi
internal inline fun <reified T : Any> coerceSettingValue(value: Any?): T? {
    return when (value) {
        is T -> value
        is String -> when (T::class) {
            Boolean::class -> value.toBooleanStrictOrNull() as? T
            Int::class -> value.toIntOrNull() as? T
            Double::class -> value.toDoubleOrNull() as? T
            Long::class -> value.toLongOrNull() as? T
            else -> null
        }
        else -> null
    }
}

/**
 * Subscribes to changes for a specific setting.
 *
 * When the specified setting changes in the target namespace, the handler is invoked
 * on the Main dispatcher (suitable for updating Compose state).
 *
 * @param namespace The namespace of the plugin whose setting to watch (e.g., "org.twonote.ui").
 *                  Use "**" to watch settings from any namespace (not recommended for performance).
 * @param key The setting key to watch for changes.
 * @param handler The callback invoked with the new value when the setting changes.
 *                The value will be coerced to type T if possible, or null if type mismatch.
 */
inline fun <reified T : Any> TwoNoteKernel.onSettingChanged(
    namespace: String,
    key: String,
    crossinline handler: (T?) -> Unit
) {
    val topic = if (namespace == "**") "**.setting.changed" else "$namespace.setting.changed"
    subscribe<SettingChangeEvent>(topic) { event ->
        if (event.key == key) {
            CoroutineScope(Dispatchers.Main).launch {
                handler(coerceSettingValue<T>(event.value))
            }
        }
    }
}
