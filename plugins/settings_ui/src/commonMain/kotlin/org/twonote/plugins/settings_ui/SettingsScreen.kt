package org.twonote.plugins.settings_ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.twonote.api.LocalAppKernel
import org.twonote.api.TwoNoteKernel
import org.twonote.api.UIContext
import org.twonote.api.extensions.listSettingSchemas
import org.twonote.api.extensions.sendRequest
import org.twonote.api.models.*
import org.twonote.api.plugin.PluginMeta
import org.twonote.api.i18n.I18nJsonLoader
import org.twonote.components.ButtonType
import org.twonote.components.TwoNoteButton
import org.twonote.components.TwoNoteDropdown

/**
 * Main settings screen displaying all registered plugin settings.
 *
 * Fetches setting schemas from all plugins via [TwoNoteKernel.listSettingSchemas] and renders
 * them in a centered, scrollable vertical layout (400dp width). Each plugin's settings are
 * grouped in a Material 3 card with a header showing the plugin's display name (fetched via
 * [PluginMeta]) or namespace as fallback.
 *
 * Setting controls are dynamically selected based on [UIHint]:
 * - [UIHint.TEXT_FIELD] → [SettingsTextField]
 * - [UIHint.TOGGLE] → [SettingsToggleButton]
 * - [UIHint.SLIDER] → [SettingsSlider]
 * - [UIHint.DROPDOWN] → [SettingsDropdown]
 *
 * Each setting displays its [SchemaEntry.description] below the control as explanatory text.
 * The screen uses [LocalAppKernel] to access the kernel instance and [rememberCoroutineScope]
 * for async operations.
 *
 * @param context UI context passed by the plugin system (currently unused)
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsScreen(context: UIContext) {
    val kernel = LocalAppKernel.current
    val scope = rememberCoroutineScope()
    val translations = rememberPluginTranslations()
    var schemas by remember { mutableStateOf<List<SettingsSchema>>(emptyList()) }
    val scrollState = rememberScrollState()

    LaunchedEffect(Unit) {
        val result = kernel.listSettingSchemas()
        schemas = result.getOrElse { emptyList() }
    }

    Row(modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(scrollState), horizontalArrangement = Arrangement.Center) {
        Column(
            modifier = Modifier.width(400.dp).fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(text = translations[I18nKeys.settingsTitle], style = MaterialTheme.typography.headlineMedium)

            for (schema in schemas) {
                val schemaName by produceState(initialValue = schema.pluginNamespace) {
                    try {
                        val response = kernel.sendRequest<PluginMeta>(
                            targetNamespace = "org.twonote.system",
                            action = "get_plugin_meta",
                            payload = schema.pluginNamespace
                        )

                        value = response.getOrNull()?.name ?: schema.pluginNamespace
                    } catch (e: Exception) {
                        value = schema.pluginNamespace
                    }
                }

                val pluginTitle = schema.localizedPluginName?.resolve() ?: schemaName

                Text(
                    text = pluginTitle,
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(size =  10.dp)
                        )
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(size = 10.dp)
                        )
                        .padding(all = 16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (setting in schema.entries) {
                            val resolvedName = setting.localizedDisplayName?.resolve() ?: setting.displayName
                            val resolvedDesc = setting.localizedDescription?.resolve() ?: setting.description
                            val effectiveSetting = remember(setting, resolvedName, resolvedDesc) {
                                setting.copy(displayName = resolvedName, description = resolvedDesc)
                            }
                            val currentValue = rememberSettingValue(effectiveSetting, schema.pluginNamespace, kernel)
                            when (effectiveSetting.uiHint) {
                                UIHint.TEXT_FIELD -> SettingsTextField(effectiveSetting, schema.pluginNamespace, kernel, scope, currentValue)
                                UIHint.TOGGLE -> SettingsToggleButton(effectiveSetting, schema.pluginNamespace, kernel, scope, currentValue)
                                UIHint.SLIDER -> SettingsSlider(effectiveSetting, schema.pluginNamespace, kernel, scope, currentValue)
                                UIHint.DROPDOWN -> SettingsDropdown(effectiveSetting, schema.pluginNamespace, kernel, scope, currentValue)
                            }
                            Text(
                                text = effectiveSetting.description,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                        }
                    }
                }
            }

            Text(
                text = translations[I18nKeys.about],
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(size = 10.dp)
                    )
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                        shape = RoundedCornerShape(size = 10.dp)
                    )
                    .padding(all = 16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TwoNoteButton(
                        onClick = {
                            scope.launch {
                                kernel.sendRequest<Boolean>(
                                    targetNamespace = "org.twonote.info",
                                    action = "open",
                                    payload = Unit
                                )
                            }
                        },
                        text = translations[I18nKeys.appInfo],
                        type = ButtonType.SECONDARY,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = translations[I18nKeys.appInfoDescription],
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}


/**
 * Loads and remembers a setting value from the backend.
 *
 * Fetches the current value via kernel request when the setting key changes. Returns the
 * persisted value or the schema's default value if none exists. The returned value remains
 * stable across recompositions until the setting key changes.
 *
 * @param setting Schema entry containing key and default value
 * @param namespace Plugin namespace owning this setting
 * @param kernel TwoNote kernel instance for making setting requests
 * @return Current setting value or default if not persisted
 */
private fun isLanguageSetting(namespace: String, key: String): Boolean =
    namespace == "org.twonote.ui" && key == "language"

@Composable
private fun rememberSettingValue(setting: SchemaEntry, namespace: String, kernel: TwoNoteKernel): Any? {
    if (isLanguageSetting(namespace, setting.key)) {
        val currentLocale by kernel.localeFlow.collectAsState()
        return currentLocale
    }

    var currentValue by remember(setting.key) { mutableStateOf<Any?>(null) }

    LaunchedEffect(setting.key) {
        val result = kernel.sendRequest<Any>(
            targetNamespace = "org.twonote.settings",
            action = "getAbsolute",
            payload = AbsoluteSettingRequest(namespace, setting.key, SettingScope.GLOBAL),
        )
        currentValue = result.getOrNull()
    }

    return currentValue ?: setting.defaultValue
}

/**
 * Dropdown component for selecting a setting value from predefined options.
 *
 * Uses [TwoNoteDropdown] to display available options. The component syncs its selected
 * value with [currentValue] and persists changes to the settings backend via kernel request.
 * Updates occur immediately when the user selects a different option.
 *
 * @param setting Schema entry defining the dropdown's options and metadata
 * @param namespace Plugin namespace owning this setting
 * @param kernel TwoNote kernel instance for making setting requests
 * @param scope Coroutine scope for launching async setting updates
 * @param currentValue Current persisted value, used to initialize the dropdown selection
 */
@Composable
private fun SettingsDropdown(setting: SchemaEntry, namespace: String, kernel: TwoNoteKernel, scope: CoroutineScope, currentValue: Any?) {
    var selectedValue by remember(setting.key) { mutableStateOf<String?>(null) }
    val options = setting.options ?: emptyList()
    
    val localeNames = if (isLanguageSetting(namespace, setting.key)) {
        rememberPluginLocaleNames()
    } else {
        emptyMap()
    }
    val resolvedOptions = setting.localizedOptions?.mapValues { (_, localized) -> localized.resolve() }

    LaunchedEffect(currentValue) {
        if (currentValue != null) {
            selectedValue = currentValue.toString()
        }
    }

    TwoNoteDropdown(
        title = setting.displayName,
        items = options,
        selectedItem = selectedValue,
        itemLabel = { option ->
            if (isLanguageSetting(namespace, setting.key)) {
                localeNames[I18nJsonLoader.normalizeLocaleTag(option)] ?: option
            } else {
                resolvedOptions?.get(option) ?: option
            }
        },
        onItemSelected = { selectedOption ->
            selectedValue = selectedOption
            scope.launch {
                if (isLanguageSetting(namespace, setting.key)) {
                    kernel.sendRequest<Unit>(
                        targetNamespace = "org.twonote.system",
                        action = "set_locale",
                        payload = selectedOption
                    )
                }
                kernel.sendRequest<Unit>(
                    targetNamespace = "org.twonote.settings",
                    action = "setAbsolute",
                    payload = AbsoluteSettingWrite(
                        namespace = namespace,
                        key = setting.key,
                        value = selectedOption,
                        scope = SettingScope.GLOBAL
                    ),
                )
            }
        },
        modifier = Modifier.fillMaxWidth()
    )
}

/**
 * Material 3 slider for adjusting numeric setting values within a defined range.
 *
 * Displays current value as label text and a horizontal slider. The component syncs its
 * slider position with [currentValue] and persists changes immediately on drag via kernel
 * request. Supports Int values or String-encoded integers, with fallback to 0 for invalid types.
 * Range and step size are derived from [SchemaEntry.minimum] and [SchemaEntry.maximum].
 *
 * @param setting Schema entry defining min/max range and metadata
 * @param namespace Plugin namespace owning this setting
 * @param kernel TwoNote kernel instance for making setting requests
 * @param scope Coroutine scope for launching async setting updates
 * @param currentValue Current persisted value, used to initialize slider position
 */
@Composable
private fun SettingsSlider(setting: SchemaEntry, namespace: String, kernel: TwoNoteKernel, scope: CoroutineScope, currentValue: Any?) {
    var sliderValue by remember(setting.key) {
        mutableStateOf(
            when (currentValue) {
                is Int -> currentValue
                is String -> currentValue.toInt()
                else -> 0
            }
        )
    }
    LaunchedEffect(currentValue) {
        if (currentValue != null) {
            sliderValue = when (currentValue) {
                is Int -> currentValue
                is String -> currentValue.toInt()
                else -> 0
            }
        }
    }

    Column {
        Text(text = "${setting.displayName}: $sliderValue", style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = sliderValue.toFloat(),
            onValueChange = { newValue ->
                sliderValue = newValue.toInt()
                scope.launch {
                    kernel.sendRequest<Unit>(
                        targetNamespace = "org.twonote.settings",
                        action = "setAbsolute",
                        payload = AbsoluteSettingWrite(
                            namespace = namespace,
                            key = setting.key,
                            value = sliderValue,
                            scope = SettingScope.GLOBAL
                        ),
                    )
                }
            },
            valueRange = (setting.minimum ?: 0).toFloat()..(setting.maximum ?: 100).toFloat(),
            steps = ((setting.maximum ?: 100) - (setting.minimum ?: 0)) / 10 - 1
        )
    }
}

/**
 * Material 3 outlined text field for editing string setting values.
 *
 * Renders an outlined text field with the setting's display name as label. The component
 * syncs its text value with [currentValue] and persists changes immediately on every
 * keystroke via kernel request. Supports any text input; non-string values are converted
 * to strings via [toString].
 *
 * @param setting Schema entry defining the setting metadata
 * @param namespace Plugin namespace owning this setting
 * @param kernel TwoNote kernel instance for making setting requests
 * @param scope Coroutine scope for launching async setting updates
 * @param currentValue Current persisted value, used to initialize the text field
 */
@Composable
private fun SettingsTextField(setting: SchemaEntry, namespace: String, kernel: TwoNoteKernel, scope: CoroutineScope, currentValue: Any?) {
    var textValue by remember(setting.displayName) { mutableStateOf("") }

    LaunchedEffect(currentValue) {
        textValue = currentValue?.toString() ?: ""
    }

    OutlinedTextField(
        value = textValue,
        onValueChange = { newValue ->
            textValue = newValue
            scope.launch {
                kernel.sendRequest<Unit>(
                    targetNamespace = "org.twonote.settings",
                    action = "setAbsolute",
                    payload = AbsoluteSettingWrite(namespace, setting.key, newValue, SettingScope.GLOBAL),
                )
            }
        },
        label = { Text(setting.displayName) },
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * Material 3 switch for toggling boolean setting values.
 *
 * Displays the setting name with a Material Switch aligned to the right. The component
 * syncs its checked state with [currentValue] and persists toggle changes immediately
 * via kernel request. Supports Boolean values or String-encoded booleans ("true"/"false"),
 * with fallback to false for invalid types. Uses Material 3 color scheme for checked
 * and unchecked states.
 *
 * @param setting Schema entry defining the setting metadata
 * @param namespace Plugin namespace owning this setting
 * @param kernel TwoNote kernel instance for making setting requests
 * @param scope Coroutine scope for launching async setting updates
 * @param currentValue Current persisted value, used to initialize switch state
 */
@Composable
private fun SettingsToggleButton(
    setting: SchemaEntry,
    namespace: String,
    kernel: TwoNoteKernel,
    scope: CoroutineScope,
    currentValue: Any?
) {
    val systemDarkTheme = isSystemInDarkTheme()
    var checked by remember(setting.key, currentValue, systemDarkTheme) {
        mutableStateOf(
            when (currentValue) {
                null -> systemDarkTheme
                is Boolean -> currentValue
                is String -> currentValue.toBooleanStrictOrNull() ?: false
                else -> false
            }
        )
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = setting.displayName,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium
        )
        Switch(
            checked = checked,
            onCheckedChange = { isChecked ->
                checked = isChecked
                scope.launch {
                    kernel.sendRequest<Unit>(
                        targetNamespace = "org.twonote.settings",
                        action = "setAbsolute",
                        payload = AbsoluteSettingWrite(
                            namespace = namespace,
                            key = setting.key,
                            value = isChecked,
                            scope = SettingScope.GLOBAL
                        ),
                    )
                }
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimaryContainer,
                checkedTrackColor = MaterialTheme.colorScheme.primaryContainer,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        )
    }
}
