package org.twonote.plugins.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.twonote.api.LocalAppKernel
import org.twonote.api.extensions.getSetting
import org.twonote.api.models.SettingScope
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize
import org.twonote.api.i18n.LocalizedString
import org.twonote.plugins.ui.layout.CompactLayout
import org.twonote.plugins.ui.layout.ExpandedLayout
import org.twonote.plugins.ui.layout.LandscapeCompactLayout
import org.twonote.plugins.ui.theme.AppTheme
import org.twonote.plugins.ui.theme.TwoNoteTheme
import androidx.compose.runtime.key

/**
 * Root composable: applies [TwoNoteTheme] and [Surface], then dispatches to the correct layout
 * based on measured window dimensions:
 *
 * | Condition | Layout |
 * |---|---|
 * | width < 600dp | [CompactLayout] |
 * | width ≥ 600dp **and** height < 480dp | [LandscapeCompactLayout] (phone landscape) |
 * | width ≥ 600dp **and** height ≥ 480dp | [ExpandedLayout] |
 *
 * Layout selection reacts to window size changes via [BoxWithConstraints]. [UIManager.popup]
 * is rendered as a [ModalBottomSheet] on compact and a [BasicAlertDialog] on wider sizes.
 *
 * @param uiManager Shared UI state including theme, popup, and layout slot content.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RootLayout(uiManager: UIManager) {
    val kernel = LocalAppKernel.current

    LaunchedEffect(Unit) {
        val isDarkTheme = kernel.getSetting(
            key = "darkTheme",
            scope = SettingScope.GLOBAL
        )
        uiManager.darkTheme = when (val v = isDarkTheme.getOrNull()) {
            is Boolean -> v
            is String -> v.toBooleanStrictOrNull()
            else -> null
        }
        val theme = kernel.getSetting(
            key = "colorTheme",
            scope = SettingScope.GLOBAL
        )
        uiManager.appTheme = when (val v = theme.getOrNull()) {
            is String -> AppTheme.valueOf(v.uppercase())
            else -> AppTheme.DHBW
        }
    }

    val darkTheme = uiManager.darkTheme ?: isSystemInDarkTheme()

    TwoNoteTheme(
        theme = uiManager.appTheme,
        darkTheme = darkTheme,
        contrast = uiManager.contrast
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val windowSize = WindowSize.basedOnWidth(maxWidth).also { uiManager.windowSize = it }
                val isPhoneLandscape = windowSize != WindowSize.COMPACT && maxHeight < 480.dp
                val screenHeight = maxHeight

                // Main Content Layer
                when {
                    isPhoneLandscape -> LandscapeCompactLayout(uiManager)
                    windowSize == WindowSize.COMPACT -> CompactLayout(uiManager)
                    else -> ExpandedLayout(uiManager)
                }

                val component = uiManager.popup
                if (component != null) {
                    // Use key to ensure unique state/animations per popup instance
                    key(component) {
                        val title: String? = when (val raw = component.context.payload["title"]) {
                            is LocalizedString -> raw.resolve()
                            is String -> raw
                            else -> null
                        }
                        val isShortContent = component.context.payload["shortContent"] as? Boolean ?: false

                        if (windowSize == WindowSize.COMPACT) {
                            // ModalBottomSheet handles scrim and drag-to-dismiss
                            val sheetMaxHeight = screenHeight * if (isShortContent) 0.5f else 0.85f
                            ModalBottomSheet(
                                onDismissRequest = { uiManager.closeCurrentPopup() },
                                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                                sheetMaxWidth = Dp.Unspecified,
                                containerColor = MaterialTheme.colorScheme.surface,
                            ) {
                                PopupBottomSheetContent(
                                    title = title,
                                    maxHeight = sheetMaxHeight,
                                ) {
                                    SelectionContainer {
                                        component.factory.Render(component.context)
                                    }
                                }
                            }
                        } else {
                            // BasicAlertDialog handles scrim and click-outside-to-dismiss
                            BasicAlertDialog(
                                onDismissRequest = { uiManager.closeCurrentPopup() },
                            ) {
                                Surface(
                                    modifier = Modifier
                                        .widthIn(min = 280.dp, max = 640.dp)
                                        .wrapContentHeight(),
                                    shape = MaterialTheme.shapes.large,
                                    tonalElevation = AlertDialogDefaults.TonalElevation,
                                ) {
                                    Column(
                                        modifier = Modifier.heightIn(max = screenHeight * 0.8f)
                                    ) {
                                        if (title != null) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 24.dp, top = 16.dp, end = 12.dp, bottom = 16.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(
                                                    text = title,
                                                    style = MaterialTheme.typography.titleMedium.copy(
                                                        fontWeight = FontWeight.SemiBold
                                                    ),
                                                    color = AlertDialogDefaults.titleContentColor,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                IconButton(
                                                    onClick = { uiManager.closeCurrentPopup() },
                                                    shape = RoundedCornerShape(20),
                                                    modifier = Modifier.size(IconSize.LARGE_DESKTOP.value),
                                                ) {
                                                    AppSvgIcon(
                                                        name = "abort",
                                                        size = IconSize.MEDIUM,
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .weight(1f, fill = false)
                                                .fillMaxWidth()
                                                .verticalScroll(rememberScrollState())
                                                .padding(
                                                    start = 24.dp,
                                                    end = 24.dp,
                                                    top = if (title == null) 24.dp else 0.dp,
                                                    bottom = 24.dp,
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            SelectionContainer {
                                                component.factory.Render(component.context)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

    }
}


/**
 * Body of a [ModalBottomSheet] popup for [WindowSize.COMPACT].
 *
 * Renders an optional [title] followed by scrollable [content] constrained to [maxHeight].
 *
 * @param title Optional header text; omitted when `null`.
 * @param maxHeight Maximum height of the sheet body in [Dp].
 * @param content Popup content composable.
 */
@Composable
fun PopupBottomSheetContent(
    title: String?,
    maxHeight: Dp,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
    ) {
        if (title != null) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            content()
        }
    }
}
