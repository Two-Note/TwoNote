package org.twonote.wasm

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize

@Composable
fun WasmUIRenderer(
    descriptor: UIDescriptor,
    onAction: (actionId: String, payload: String?) -> Unit,
    modifier: Modifier = Modifier,
    translate: (String) -> String = { it },
) {
    RenderDescriptor(descriptor = descriptor, onAction = onAction, modifier = modifier, translate = translate)
}

@OptIn(FlowPreview::class)
@Composable
private fun RenderDescriptor(
    descriptor: UIDescriptor,
    onAction: (actionId: String, payload: String?) -> Unit,
    modifier: Modifier = Modifier,
    translate: (String) -> String = { it },
) {
    val styledModifier = applyNodeStyle(modifier, descriptor.style)

    when (descriptor) {
        is UIDescriptor.Button -> {
            RenderButton(descriptor, onAction, styledModifier, translate)
        }

        is UIDescriptor.Text -> {
            val baseStyle = when (descriptor.role) {
                TextRole.HEADLINE -> MaterialTheme.typography.headlineMedium
                TextRole.TITLE -> MaterialTheme.typography.titleMedium
                TextRole.BODY -> MaterialTheme.typography.bodyLarge
                TextRole.LABEL -> MaterialTheme.typography.labelMedium
            }
            val style = if (descriptor.bold) baseStyle.copy(fontWeight = FontWeight.Bold) else baseStyle
            val semanticsMod = if (descriptor.role == TextRole.HEADLINE || descriptor.role == TextRole.TITLE) {
                styledModifier.semantics { heading() }
            } else {
                styledModifier
            }
            Text(
                text = translate(descriptor.content),
                style = style,
                color = resolveColorRole(descriptor.colorRole),
                modifier = semanticsMod,
            )
        }

        is UIDescriptor.Input -> {
            RenderInput(descriptor, onAction, styledModifier, translate)
        }

        is UIDescriptor.Column -> {
            val colMod = if (descriptor.style?.scrollable == true) {
                styledModifier.verticalScroll(rememberScrollState()).padding(4.dp)
            } else {
                styledModifier.padding(4.dp)
            }
            Column(
                verticalArrangement = Arrangement.spacedBy(descriptor.spacingDp.coerceAtLeast(0).dp),
                horizontalAlignment = resolveHorizontalAlignment(descriptor.alignment),
                modifier = colMod,
            ) {
                descriptor.children.forEach { child ->
                    key(child.id) {
                        val weight = child.style?.weight?.takeIf { it > 0f }
                        val childMod = if (weight != null) Modifier.weight(weight) else Modifier
                        RenderDescriptor(descriptor = child, onAction = onAction, modifier = childMod, translate = translate)
                    }
                }
            }
        }

        is UIDescriptor.Row -> {
            val rowMod = if (descriptor.style?.scrollable == true) {
                styledModifier.horizontalScroll(rememberScrollState()).padding(4.dp)
            } else {
                styledModifier.padding(4.dp)
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(descriptor.spacingDp.coerceAtLeast(0).dp),
                verticalAlignment = resolveVerticalAlignment(descriptor.alignment),
                modifier = rowMod,
            ) {
                descriptor.children.forEach { child ->
                    key(child.id) {
                        val weight = child.style?.weight?.takeIf { it > 0f }
                        val childMod = if (weight != null) Modifier.weight(weight) else Modifier
                        RenderDescriptor(descriptor = child, onAction = onAction, modifier = childMod, translate = translate)
                    }
                }
            }
        }

        is UIDescriptor.LazyColumn -> {
            LazyColumn(
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(descriptor.spacingDp.coerceAtLeast(0).dp),
                modifier = styledModifier,
            ) {
                items(items = descriptor.children, key = { it.id }) { child ->
                    RenderDescriptor(descriptor = child, onAction = onAction, translate = translate)
                }
            }
        }

        is UIDescriptor.Card -> {
            val cardMod = if (descriptor.actionId != null) {
                styledModifier
                    .semantics(mergeDescendants = true) {}
                    .clickable { onAction(descriptor.actionId, null) }
            } else {
                styledModifier
            }
            Card(modifier = cardMod) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(12.dp),
                ) {
                    descriptor.children.forEach { child ->
                        key(child.id) {
                            RenderDescriptor(descriptor = child, onAction = onAction, translate = translate)
                        }
                    }
                }
            }
        }

        is UIDescriptor.Switch -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = styledModifier,
            ) {
                descriptor.label?.let {
                    Text(text = translate(it), style = MaterialTheme.typography.bodyLarge)
                }
                Switch(
                    checked = descriptor.checked,
                    onCheckedChange = { checked ->
                        descriptor.actionId?.let { onAction(it, checked.toString()) }
                    },
                )
            }
        }

        is UIDescriptor.Slider -> {
            val safeMin = minOf(descriptor.min, descriptor.max)
            val safeMax = maxOf(descriptor.min, descriptor.max)
            var sliderValue by remember(descriptor.id, descriptor.value, safeMin, safeMax) {
                mutableStateOf(descriptor.value.coerceIn(safeMin, safeMax))
            }
            Slider(
                value = sliderValue.coerceIn(safeMin, safeMax),
                onValueChange = { next -> sliderValue = next },
                onValueChangeFinished = {
                    descriptor.actionId?.let { onAction(it, sliderValue.toString()) }
                },
                valueRange = safeMin..safeMax,
                modifier = styledModifier,
            )
        }

        is UIDescriptor.Dropdown -> {
            var expanded by remember(descriptor.id) { mutableStateOf(false) }
            Box(modifier = styledModifier) {
                OutlinedButton(onClick = { expanded = true }) {
                    val selectedText = translate(descriptor.selected)
                    val text = if (descriptor.label != null) {
                        "${translate(descriptor.label)}: $selectedText"
                    } else {
                        selectedText
                    }
                    Text(text = text)
                }
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                ) {
                    descriptor.options.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(translate(option)) },
                            onClick = {
                                expanded = false
                                descriptor.actionId?.let { onAction(it, option) }
                            },
                        )
                    }
                }
            }
        }

        is UIDescriptor.Icon -> {
            val iconMod = if (descriptor.contentDescription != null) {
                styledModifier.semantics { contentDescription = translate(descriptor.contentDescription) }
            } else {
                styledModifier
            }
            AppSvgIcon(
                name = descriptor.name,
                size = resolveIconSize(descriptor.size),
                tint = resolveColorRole(descriptor.colorRole),
                modifier = iconMod,
            )
        }

        is UIDescriptor.IconButton -> {
            IconButton(
                onClick = { descriptor.actionId?.let { onAction(it, null) } },
                modifier = styledModifier.semantics { contentDescription = translate(descriptor.contentDescription) },
            ) {
                AppSvgIcon(
                    name = descriptor.name,
                    size = resolveIconSize(descriptor.size),
                    tint = resolveColorRole(descriptor.colorRole),
                )
            }
        }

        is UIDescriptor.Spacer -> {
            Spacer(
                modifier = styledModifier
                    .width(descriptor.widthDp.coerceAtLeast(0).dp)
                    .height(descriptor.heightDp.coerceAtLeast(0).dp),
            )
        }

        is UIDescriptor.Divider -> {
            HorizontalDivider(modifier = styledModifier)
        }

        is UIDescriptor.Canvas -> {
            RenderCanvas(descriptor, onAction, styledModifier, translate)
        }

        is UIDescriptor.Box -> {
            Box(
                contentAlignment = resolveBoxAlignment(descriptor.contentAlignment),
                modifier = styledModifier,
            ) {
                descriptor.children.forEach { child ->
                    key(child.id) {
                        RenderDescriptor(descriptor = child, onAction = onAction, translate = translate)
                    }
                }
            }
        }

        is UIDescriptor.Grid -> {
            RenderGrid(descriptor, onAction, styledModifier, translate)
        }

        is UIDescriptor.Tabs -> {
            RenderTabs(descriptor, onAction, styledModifier, translate)
        }

        is UIDescriptor.Expandable -> {
            RenderExpandable(descriptor, onAction, styledModifier, translate)
        }

        is UIDescriptor.Checkbox -> {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = styledModifier,
            ) {
                Checkbox(
                    checked = descriptor.checked,
                    onCheckedChange = { checked ->
                        descriptor.actionId?.let { onAction(it, checked.toString()) }
                    },
                    enabled = descriptor.enabled,
                )
                descriptor.label?.let {
                    Text(text = translate(it), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }

        is UIDescriptor.ChipGroup -> {
            RenderChipGroup(descriptor, onAction, styledModifier, translate)
        }

        is UIDescriptor.Progress -> {
            RenderProgress(descriptor, styledModifier, translate)
        }

        is UIDescriptor.ListItem -> {
            RenderListItem(descriptor, onAction, styledModifier, translate)
        }

        is UIDescriptor.Banner -> {
            RenderBanner(descriptor, onAction, styledModifier, translate)
        }

        is UIDescriptor.CodeBlock -> {
            RenderCodeBlock(descriptor, styledModifier)
        }

        is UIDescriptor.Badge -> {
            Badge(
                containerColor = resolveColorRole(descriptor.colorRole),
                modifier = styledModifier,
            ) {
                Text(text = translate(descriptor.text))
            }
        }

        is UIDescriptor.Dialog -> {
            RenderDialog(descriptor, onAction, translate)
        }
    }
}

@Composable
private fun applyNodeStyle(base: Modifier, style: NodeStyle?): Modifier {
    if (style == null) return base
    var mod = base
    if (style.fillMaxWidth) mod = mod.fillMaxWidth()
    if (style.fillMaxHeight) mod = mod.fillMaxHeight()
    style.widthDp?.takeIf { it >= 0 }?.let { mod = mod.width(it.dp) }
    style.heightDp?.takeIf { it >= 0 }?.let { mod = mod.height(it.dp) }
    val radius = (style.cornerRadiusDp ?: 0).coerceAtLeast(0)
    val shape = RoundedCornerShape(radius.dp)
    if (radius > 0) mod = mod.clip(shape)
    style.background?.let { mod = mod.background(resolveColorRole(it), shape) }
    style.borderColor?.let { mod = mod.border(1.dp, resolveColorRole(it), shape) }
    style.paddingDp?.takeIf { it >= 0 }?.let { mod = mod.padding(it.dp) }
    return mod
}

@Composable
private fun RenderButton(
    descriptor: UIDescriptor.Button,
    onAction: (String, String?) -> Unit,
    modifier: Modifier,
    translate: (String) -> String,
) {
    val onClick: () -> Unit = { descriptor.actionId?.let { onAction(it, null) } }
    val content: @Composable () -> Unit = {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            descriptor.leadingIcon?.let { iconName ->
                AppSvgIcon(
                    name = iconName,
                    size = IconSize.SMALL,
                    tint = if (descriptor.variant == ButtonVariant.FILLED || descriptor.variant == ButtonVariant.DANGER) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }
            Text(text = translate(descriptor.label))
        }
    }
    when (descriptor.variant) {
        ButtonVariant.FILLED -> Button(onClick = onClick, enabled = descriptor.enabled, modifier = modifier) { content() }
        ButtonVariant.OUTLINED -> OutlinedButton(onClick = onClick, enabled = descriptor.enabled, modifier = modifier) { content() }
        ButtonVariant.TEXT -> TextButton(onClick = onClick, enabled = descriptor.enabled, modifier = modifier) { content() }
        ButtonVariant.TONAL -> FilledTonalButton(onClick = onClick, enabled = descriptor.enabled, modifier = modifier) { content() }
        ButtonVariant.DANGER -> Button(
            onClick = onClick,
            enabled = descriptor.enabled,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
            modifier = modifier,
        ) { content() }
    }
}

@OptIn(FlowPreview::class)
@Composable
private fun RenderInput(
    descriptor: UIDescriptor.Input,
    onAction: (String, String?) -> Unit,
    modifier: Modifier,
    translate: (String) -> String,
) {
    var value by remember(descriptor.id) { mutableStateOf(descriptor.value) }
    var lastEmitted by remember(descriptor.id) { mutableStateOf(descriptor.value) }

    LaunchedEffect(descriptor.id, descriptor.value) {
        if (descriptor.value != lastEmitted) {
            value = descriptor.value
            lastEmitted = descriptor.value
        }
    }

    val onChangeActionId = descriptor.onChangeActionId
    if (onChangeActionId != null) {
        LaunchedEffect(descriptor.id, onChangeActionId) {
            snapshotFlow { value }
                .drop(1)
                .debounce(250)
                .collect { v ->
                    lastEmitted = v
                    onAction(onChangeActionId, v)
                }
        }
    }

    val keyboardType = when (descriptor.keyboardType) {
        KeyboardTypeRole.TEXT -> KeyboardType.Text
        KeyboardTypeRole.NUMBER -> KeyboardType.Number
        KeyboardTypeRole.EMAIL -> KeyboardType.Email
        KeyboardTypeRole.URI -> KeyboardType.Uri
    }
    val translatedError = descriptor.errorText?.let { translate(it) }

    OutlinedTextField(
        value = value,
        onValueChange = { if (!descriptor.readOnly) value = it },
        readOnly = descriptor.readOnly,
        singleLine = !descriptor.multiline,
        maxLines = if (descriptor.multiline) descriptor.maxLines.coerceAtLeast(2) else 1,
        isError = descriptor.isError,
        supportingText = translatedError?.let { { Text(it, color = MaterialTheme.colorScheme.error) } },
        label = descriptor.label?.let { { Text(translate(it)) } },
        placeholder = if (descriptor.placeholder.isNotEmpty()) {
            { Text(translate(descriptor.placeholder)) }
        } else null,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = if (descriptor.multiline) ImeAction.Default else ImeAction.Done,
        ),
        modifier = modifier.fillMaxWidth().semantics {
            if (descriptor.isError && translatedError != null) error(translatedError)
        },
    )
}

@Composable
private fun RenderGrid(
    descriptor: UIDescriptor.Grid,
    onAction: (String, String?) -> Unit,
    modifier: Modifier,
    translate: (String) -> String,
) {
    val cols = descriptor.columns.coerceAtLeast(1)
    val spacing = descriptor.spacingDp.coerceAtLeast(0).dp
    val rows = descriptor.children.chunked(cols)
    Column(
        verticalArrangement = Arrangement.spacedBy(spacing),
        modifier = modifier.fillMaxWidth(),
    ) {
        rows.forEach { rowChildren ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(spacing),
                modifier = Modifier.fillMaxWidth(),
            ) {
                rowChildren.forEach { child ->
                    key(child.id) {
                        Box(modifier = Modifier.weight(1f)) {
                            RenderDescriptor(descriptor = child, onAction = onAction, translate = translate)
                        }
                    }
                }
                repeat(cols - rowChildren.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun RenderTabs(
    descriptor: UIDescriptor.Tabs,
    onAction: (String, String?) -> Unit,
    modifier: Modifier,
    translate: (String) -> String,
) {
    if (descriptor.tabs.isEmpty()) return
    val safeIndex = descriptor.selectedIndex.coerceIn(0, descriptor.tabs.lastIndex)
    Column(modifier = modifier.fillMaxWidth()) {
        PrimaryTabRow(selectedTabIndex = safeIndex) {
            descriptor.tabs.forEachIndexed { index, tab ->
                Tab(
                    selected = index == safeIndex,
                    onClick = { descriptor.actionId?.let { onAction(it, index.toString()) } },
                    text = { Text(translate(tab.label)) },
                    icon = tab.icon?.let { iconName ->
                        {
                            AppSvgIcon(
                                name = iconName,
                                size = IconSize.SMALL,
                                tint = if (index == safeIndex) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    },
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        RenderDescriptor(
            descriptor = descriptor.tabs[safeIndex].content,
            onAction = onAction,
            translate = translate,
        )
    }
}

@Composable
private fun RenderExpandable(
    descriptor: UIDescriptor.Expandable,
    onAction: (String, String?) -> Unit,
    modifier: Modifier,
    translate: (String) -> String,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .clickable { descriptor.actionId?.let { onAction(it, (!descriptor.expanded).toString()) } }
                .padding(vertical = 8.dp, horizontal = 4.dp),
        ) {
            Text(
                text = translate(descriptor.title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            Text(
                text = if (descriptor.expanded) "−" else "+",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (descriptor.expanded) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(start = 8.dp, top = 4.dp),
            ) {
                descriptor.children.forEach { child ->
                    key(child.id) {
                        RenderDescriptor(descriptor = child, onAction = onAction, translate = translate)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RenderChipGroup(
    descriptor: UIDescriptor.ChipGroup,
    onAction: (String, String?) -> Unit,
    modifier: Modifier,
    translate: (String) -> String,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier,
    ) {
        descriptor.chips.forEach { chip ->
            FilterChip(
                selected = chip.selected,
                onClick = { descriptor.actionId?.let { onAction(it, chip.id) } },
                label = { Text(translate(chip.label)) },
                leadingIcon = chip.icon?.let { iconName ->
                    {
                        AppSvgIcon(
                            name = iconName,
                            size = IconSize.SMALL,
                            tint = if (chip.selected) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun RenderProgress(
    descriptor: UIDescriptor.Progress,
    modifier: Modifier,
    translate: (String) -> String,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier,
    ) {
        descriptor.label?.let {
            Text(text = translate(it), style = MaterialTheme.typography.labelMedium)
        }
        val clamped = descriptor.value?.coerceIn(0f, 1f)
        when (descriptor.variant) {
            ProgressVariant.LINEAR -> {
                if (clamped != null) {
                    LinearProgressIndicator(progress = { clamped }, modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            ProgressVariant.CIRCULAR -> {
                if (clamped != null) {
                    CircularProgressIndicator(progress = { clamped })
                } else {
                    CircularProgressIndicator()
                }
            }
        }
    }
}

@Composable
private fun RenderListItem(
    descriptor: UIDescriptor.ListItem,
    onAction: (String, String?) -> Unit,
    modifier: Modifier,
    translate: (String) -> String,
) {
    val itemMod = if (descriptor.actionId != null) {
        modifier.clickable { onAction(descriptor.actionId, null) }
    } else {
        modifier
    }
    ListItem(
        headlineContent = { Text(translate(descriptor.title)) },
        supportingContent = descriptor.subtitle?.let { { Text(translate(it)) } },
        leadingContent = descriptor.leadingIcon?.let { iconName ->
            {
                AppSvgIcon(
                    name = iconName,
                    size = IconSize.MEDIUM,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        trailingContent = if (descriptor.trailingText != null || descriptor.trailingIcon != null) {
            {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    descriptor.trailingText?.let {
                        Text(text = translate(it), style = MaterialTheme.typography.labelMedium)
                    }
                    descriptor.trailingIcon?.let { iconName ->
                        AppSvgIcon(
                            name = iconName,
                            size = IconSize.SMALL,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else null,
        modifier = itemMod,
    )
}

@Composable
private fun RenderBanner(
    descriptor: UIDescriptor.Banner,
    onAction: (String, String?) -> Unit,
    modifier: Modifier,
    translate: (String) -> String,
) {
    val (bgColor, fgColor) = when (descriptor.severity) {
        BannerSeverity.INFO -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        BannerSeverity.SUCCESS -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        BannerSeverity.WARNING -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        BannerSeverity.ERROR -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(
        color = bgColor,
        contentColor = fgColor,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                descriptor.title?.let {
                    Text(
                        text = translate(it),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = translate(descriptor.message),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            descriptor.dismissActionId?.let { actionId ->
                IconButton(onClick = { onAction(actionId, null) }) {
                    AppSvgIcon(
                        name = "abort",
                        size = IconSize.SMALL,
                        tint = fgColor,
                    )
                }
            }
        }
    }
}

@Composable
private fun RenderCodeBlock(
    descriptor: UIDescriptor.CodeBlock,
    modifier: Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            descriptor.language?.let { lang ->
                Text(
                    text = lang,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
            Text(
                text = descriptor.code,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            )
        }
    }
}

@Composable
private fun RenderDialog(
    descriptor: UIDescriptor.Dialog,
    onAction: (String, String?) -> Unit,
    translate: (String) -> String,
) {
    if (!descriptor.open) return
    AlertDialog(
        onDismissRequest = { descriptor.dismissActionId?.let { onAction(it, null) } },
        title = { Text(translate(descriptor.title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                descriptor.children.forEach { child ->
                    key(child.id) {
                        RenderDescriptor(descriptor = child, onAction = onAction, translate = translate)
                    }
                }
            }
        },
        confirmButton = {
            descriptor.confirmLabel?.let { label ->
                Button(onClick = { descriptor.confirmActionId?.let { onAction(it, null) } }) {
                    Text(translate(label))
                }
            }
        },
        dismissButton = descriptor.dismissLabel?.let { label ->
            {
                TextButton(onClick = { descriptor.dismissActionId?.let { onAction(it, null) } }) {
                    Text(translate(label))
                }
            }
        },
    )
}

@Composable
private fun RenderCanvas(
    descriptor: UIDescriptor.Canvas,
    onAction: (String, String?) -> Unit,
    modifier: Modifier,
    translate: (String) -> String,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariantColor = MaterialTheme.colorScheme.onSurfaceVariant
    val errorColor = MaterialTheme.colorScheme.error
    val surfaceVariantColor = MaterialTheme.colorScheme.surfaceVariant
    val primaryContainerColor = MaterialTheme.colorScheme.primaryContainer
    val onPrimaryContainerColor = MaterialTheme.colorScheme.onPrimaryContainer
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val secondaryContainerColor = MaterialTheme.colorScheme.secondaryContainer
    val outlineColor = MaterialTheme.colorScheme.outline
    val textMeasurer = rememberTextMeasurer()

    fun commandColor(hex: Long?, role: ColorRole): Color {
        if (hex != null) {
            val argb = if (hex in 0L..0xFFFFFFL) hex or 0xFF000000L else hex
            return Color(argb)
        }
        return when (role) {
            ColorRole.PRIMARY -> primaryColor
            ColorRole.ON_PRIMARY -> onPrimaryColor
            ColorRole.SURFACE -> surfaceColor
            ColorRole.ON_SURFACE -> onSurfaceColor
            ColorRole.ON_SURFACE_VARIANT -> onSurfaceVariantColor
            ColorRole.ERROR -> errorColor
            ColorRole.SURFACE_VARIANT -> surfaceVariantColor
            ColorRole.PRIMARY_CONTAINER -> primaryContainerColor
            ColorRole.ON_PRIMARY_CONTAINER -> onPrimaryContainerColor
            ColorRole.SECONDARY -> secondaryColor
            ColorRole.SECONDARY_CONTAINER -> secondaryContainerColor
            ColorRole.OUTLINE -> outlineColor
        }
    }

    val safeHeight = descriptor.heightDp.coerceAtLeast(1).dp
    var finalMod = if (descriptor.widthDp != null) {
        modifier.width(descriptor.widthDp.coerceAtLeast(1).dp).height(safeHeight).clipToBounds()
    } else {
        modifier.fillMaxWidth().height(safeHeight).clipToBounds()
    }
    if (descriptor.contentDescription != null) {
        finalMod = finalMod.semantics { contentDescription = translate(descriptor.contentDescription) }
    }
    descriptor.onTapActionId?.let { tapAction ->
        finalMod = finalMod.pointerInput(tapAction) {
            detectTapGestures { offset ->
                onAction(tapAction, "${offset.x},${offset.y}")
            }
        }
    }
    descriptor.onDragActionId?.let { dragAction ->
        finalMod = finalMod.pointerInput(dragAction) {
            detectDragGestures { change, _ ->
                change.consume()
                onAction(dragAction, "${change.position.x},${change.position.y}")
            }
        }
    }

    Canvas(modifier = finalMod) {
        descriptor.commands.forEach { cmd ->
            when (cmd) {
                is DrawCommand.Line -> drawLine(
                    color = commandColor(cmd.colorHex, cmd.colorRole),
                    start = Offset(cmd.x1, cmd.y1),
                    end = Offset(cmd.x2, cmd.y2),
                    strokeWidth = cmd.strokeWidth,
                )
                is DrawCommand.Rect -> drawRect(
                    color = commandColor(cmd.colorHex, cmd.colorRole),
                    topLeft = Offset(cmd.x, cmd.y),
                    size = Size(cmd.width, cmd.height),
                    style = if (cmd.strokeWidth > 0f) Stroke(cmd.strokeWidth) else androidx.compose.ui.graphics.drawscope.Fill,
                )
                is DrawCommand.Circle -> drawCircle(
                    color = commandColor(cmd.colorHex, cmd.colorRole),
                    radius = cmd.radius,
                    center = Offset(cmd.cx, cmd.cy),
                    style = if (cmd.strokeWidth > 0f) Stroke(cmd.strokeWidth) else androidx.compose.ui.graphics.drawscope.Fill,
                )
                is DrawCommand.RoundRect -> drawRoundRect(
                    color = commandColor(cmd.colorHex, cmd.colorRole),
                    topLeft = Offset(cmd.x, cmd.y),
                    size = Size(cmd.width, cmd.height),
                    cornerRadius = CornerRadius(cmd.radiusX, cmd.radiusY),
                    style = if (cmd.strokeWidth > 0f) Stroke(cmd.strokeWidth) else androidx.compose.ui.graphics.drawscope.Fill,
                )
                is DrawCommand.Arc -> drawArc(
                    color = commandColor(cmd.colorHex, cmd.colorRole),
                    startAngle = cmd.startAngle,
                    sweepAngle = cmd.sweepAngle,
                    useCenter = cmd.useCenter,
                    topLeft = Offset(cmd.x, cmd.y),
                    size = Size(cmd.width, cmd.height),
                    style = if (cmd.strokeWidth > 0f) Stroke(cmd.strokeWidth) else androidx.compose.ui.graphics.drawscope.Fill,
                )
                is DrawCommand.Path -> if (cmd.points.size >= 2) {
                    val path = Path().apply {
                        moveTo(cmd.points[0].x, cmd.points[0].y)
                        for (i in 1 until cmd.points.size) {
                            lineTo(cmd.points[i].x, cmd.points[i].y)
                        }
                        if (cmd.closed) close()
                    }
                    drawPath(
                        path = path,
                        color = commandColor(cmd.colorHex, cmd.colorRole),
                        style = if (cmd.strokeWidth > 0f) Stroke(cmd.strokeWidth) else androidx.compose.ui.graphics.drawscope.Fill,
                    )
                }
                is DrawCommand.Text -> {
                    val result = textMeasurer.measure(
                        text = translate(cmd.text),
                        style = TextStyle(
                            color = commandColor(cmd.colorHex, cmd.colorRole),
                            fontSize = cmd.fontSizeSp.coerceAtLeast(6f).sp,
                        ),
                    )
                    drawText(
                        textLayoutResult = result,
                        topLeft = Offset(cmd.x, cmd.y),
                    )
                }
            }
        }
    }
}

private fun resolveHorizontalAlignment(role: AlignmentRole): Alignment.Horizontal = when (role) {
    AlignmentRole.CENTER, AlignmentRole.TOP_CENTER, AlignmentRole.BOTTOM_CENTER -> Alignment.CenterHorizontally
    AlignmentRole.END, AlignmentRole.TOP_END, AlignmentRole.BOTTOM_END -> Alignment.End
    else -> Alignment.Start
}

private fun resolveVerticalAlignment(role: AlignmentRole): Alignment.Vertical = when (role) {
    AlignmentRole.TOP_START, AlignmentRole.TOP_CENTER, AlignmentRole.TOP_END -> Alignment.Top
    AlignmentRole.BOTTOM_START, AlignmentRole.BOTTOM_CENTER, AlignmentRole.BOTTOM_END -> Alignment.Bottom
    else -> Alignment.CenterVertically
}

private fun resolveBoxAlignment(role: AlignmentRole): Alignment = when (role) {
    AlignmentRole.START, AlignmentRole.TOP_START -> Alignment.TopStart
    AlignmentRole.TOP_CENTER -> Alignment.TopCenter
    AlignmentRole.END, AlignmentRole.TOP_END -> Alignment.TopEnd
    AlignmentRole.CENTER -> Alignment.Center
    AlignmentRole.BOTTOM_START -> Alignment.BottomStart
    AlignmentRole.BOTTOM_CENTER -> Alignment.BottomCenter
    AlignmentRole.BOTTOM_END -> Alignment.BottomEnd
}

@Composable
private fun resolveColorRole(role: ColorRole): Color = when (role) {
    ColorRole.PRIMARY -> MaterialTheme.colorScheme.primary
    ColorRole.ON_PRIMARY -> MaterialTheme.colorScheme.onPrimary
    ColorRole.SURFACE -> MaterialTheme.colorScheme.surface
    ColorRole.ON_SURFACE -> MaterialTheme.colorScheme.onSurface
    ColorRole.ON_SURFACE_VARIANT -> MaterialTheme.colorScheme.onSurfaceVariant
    ColorRole.ERROR -> MaterialTheme.colorScheme.error
    ColorRole.SURFACE_VARIANT -> MaterialTheme.colorScheme.surfaceVariant
    ColorRole.PRIMARY_CONTAINER -> MaterialTheme.colorScheme.primaryContainer
    ColorRole.ON_PRIMARY_CONTAINER -> MaterialTheme.colorScheme.onPrimaryContainer
    ColorRole.SECONDARY -> MaterialTheme.colorScheme.secondary
    ColorRole.SECONDARY_CONTAINER -> MaterialTheme.colorScheme.secondaryContainer
    ColorRole.OUTLINE -> MaterialTheme.colorScheme.outline
}

private fun resolveIconSize(role: IconSizeRole): IconSize = when (role) {
    IconSizeRole.TINY -> IconSize.TINY
    IconSizeRole.XS -> IconSize.XS
    IconSizeRole.SMALL -> IconSize.SMALL
    IconSizeRole.MEDIUM -> IconSize.MEDIUM
    IconSizeRole.LARGE_DESKTOP -> IconSize.LARGE_DESKTOP
    IconSizeRole.LARGE_MOBILE -> IconSize.LARGE_MOBILE
}

@Preview
@Composable
private fun WasmUIRendererPreview_Light() {
    MaterialTheme(colorScheme = lightColorScheme()) {
        WasmUIRenderer(
            descriptor = WasmUIRendererPreviewData.sample,
            onAction = { _, _ -> },
        )
    }
}

@Preview
@Composable
private fun WasmUIRendererPreview_Dark() {
    MaterialTheme(colorScheme = darkColorScheme()) {
        WasmUIRenderer(
            descriptor = WasmUIRendererPreviewData.sample,
            onAction = { _, _ -> },
        )
    }
}

private object WasmUIRendererPreviewData {
    val sample = UIDescriptor.Column(
        id = "root",
        children = listOf(
            UIDescriptor.Text(id = "title", content = "Sample Wasm Plugin", role = TextRole.TITLE),
            UIDescriptor.Input(id = "input", value = "Hello", label = "Note"),
            UIDescriptor.Button(id = "btn", label = "Submit", actionId = "submit"),
        ),
    )
}
