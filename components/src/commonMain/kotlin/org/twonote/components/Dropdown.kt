package org.twonote.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize

/**
 * Represents an item in a dropdown menu.
 *
 * @property key Unique identifier for the item
 * @property name Display text shown in the dropdown
 */
data class DropdownItem(
    val key: String,
    val name: String
)

/**
 * Material 3 dropdown menu with outlined text field trigger.
 *
 * Displays a read-only text field that opens a popup menu when clicked. The menu appears below the trigger
 * with a 4dp gap, matching the trigger width and limited to 50% of available height. Automatically closes
 * when an item is selected or focus is lost.
 *
 * @param title Label displayed above the text field
 * @param items List of selectable dropdown items
 * @param onItemSelected Callback invoked when user selects an item
 * @param modifier Applied to the root Box container (default: 225.dp width)
 * @param selectedItem Currently selected item, or `null` if none selected
 * @param trailingIcon Optional custom icon composable receiving expanded state; defaults to folder icons
 */
@Composable
fun TwoNoteDropdown(
    title: String,
    items: List<DropdownItem>,
    onItemSelected: (DropdownItem) -> Unit,
    modifier: Modifier = Modifier.width(225.dp),
    selectedItem: DropdownItem? = null,
    trailingIcon: @Composable ((Boolean) -> Unit)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    var triggerHeight by remember { mutableStateOf(0) }
    var triggerWidth by remember { mutableStateOf(0) }

    Box(modifier = modifier) {
        OutlinedTextField(
            value = selectedItem?.name ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text(title) },
            trailingIcon = {
                if (trailingIcon != null) {
                    trailingIcon(expanded)
                } else {
                    AppSvgIcon(
                        name = if (expanded) "closeFolder" else "openFolder",
                        size = IconSize.MEDIUM,
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { coordinates ->
                    triggerHeight = coordinates.size.height
                    triggerWidth = coordinates.size.width
                }
        )

        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable { expanded = !expanded }
        )

        if (expanded) {
            val density = LocalDensity.current
            val gapPx = with(density) { 4.dp.toPx().toInt() }

            Popup(
                alignment = Alignment.TopStart,
                offset = IntOffset(0, triggerHeight + gapPx),
                onDismissRequest = { expanded = false },
                properties = PopupProperties(focusable = true),
            ) {
                BoxWithConstraints {
                    Surface(
                        modifier = Modifier
                            .width(with(density) { triggerWidth.toDp() })
                            .heightIn(max = maxHeight * 0.5f),
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 8.dp,
                    ) {
                        Column(
                            modifier = Modifier.verticalScroll(rememberScrollState())
                        ) {
                            items.forEach { item ->
                                DropdownMenuItem(
                                    text = { Text(item.name) },
                                    onClick = {
                                        onItemSelected(item)
                                        expanded = false
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
