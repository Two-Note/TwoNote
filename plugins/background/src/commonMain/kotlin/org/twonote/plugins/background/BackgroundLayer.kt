package org.twonote.plugins.background

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import org.twonote.api.TwoNoteKernel
import org.twonote.api.LocalAppKernel
import org.twonote.api.extensions.*
import org.twonote.api.plugin.AutoPlugin
import org.twonote.api.plugin.Plugin
import org.twonote.api.plugin.PluginMeta
import org.twonote.api.models.*
import org.twonote.plugins.editor.models.LayerContext
import org.twonote.plugins.editor.models.LayerInstance
import org.twonote.plugins.editor.models.LayerPlugin
import org.twonote.plugins.editor.models.LayoutAnchor
import org.twonote.plugins.editor.models.ModeDefinition
import org.twonote.icons.AppSvgIcon
import org.twonote.icons.IconSize


/**
 * Background pattern types.
 */
@Serializable
enum class BackgroundPattern {
    NONE,
    LINES,
    GRID,
    PDF
}

/**
 * Serializable state for the background layer.
 */
@Serializable
data class BackgroundState(
    val pattern: BackgroundPattern = BackgroundPattern.GRID,
    val spacing: Float = 40f, // spacing in dp
    val lineColor: Long = 0xFFE0E0E0L,
    val backgroundColor: Long = 0xFFFFFFFFL,
    val pdfPath: String? = null
)

/**
 * Platform PDF page renderer.
 */
expect class PdfPageRenderer() {
    suspend fun renderPages(pdfBytes: ByteArray): List<ImageBitmap>
}

/**
 * BackgroundLayerPlugin descriptor.
 */
/**
 * Lightweight settings cache for synchronous default values.
 */
object BackgroundSettings {
    var defaultPattern: BackgroundPattern = BackgroundPattern.GRID
    var defaultSpacing: Float = 40f
    var defaultLineColor: Long = 0xFFE0E0E0L
}

/**
 * BackgroundLayerPlugin descriptor.
 */
class BackgroundLayerPlugin(private val pluginKernel: TwoNoteKernel) : LayerPlugin {
    override val localName = "background"
    override val displayName = "Background"
    override val localizedDisplayName = localized(I18nKeys.pluginName)
    override val layerType = LayerType.BACKGROUND
    override val stateSerializer: KSerializer<*> = BackgroundState.serializer()
    override val modes = emptyList<ModeDefinition>()

    override fun defaultState(): Any = BackgroundState(
        pattern = BackgroundSettings.defaultPattern,
        spacing = BackgroundSettings.defaultSpacing,
        lineColor = BackgroundSettings.defaultLineColor
    )

    override fun createInstance(instanceId: String, context: LayerContext): LayerInstance<*> =
        BackgroundLayer(instanceId, context, pluginKernel, defaultState() as BackgroundState)
}

/**
 * Kernel entry point plugin.
 */
@AutoPlugin
class BackgroundCodecPlugin : Plugin {
    override val metadata = PluginMeta(
        name = "Background Plugin",
        description = "Provides customizable lines/grid/PDF background",
        namespace = "org.twonote.background",
        version = "1.0.0",
        capabilities = listOf(
            "org.twonote.editor.registerLayer",
            "org.twonote.io.workspace.readBytes",
            "org.twonote.io.workspace.list",
            "org.twonote.io.workspace.listRecursive",
            "org.twonote.settings.*"
        ),
        dependencies = listOf(
            "org.twonote.editor@^1.0.0",
            "org.twonote.io@^1.0.0",
            "org.twonote.settings@^1.0.0"
        ),
        subscribedEvents = emptyList()
    )

    override suspend fun load(kernel: TwoNoteKernel) {
        kernel.registerSettingSchema(
            SettingsSchema(
                pluginNamespace = "org.twonote.background",
                localizedPluginName = localized(I18nKeys.pluginName),
                entries = listOf(
                    SchemaEntry(
                        key = "defaultPattern",
                        displayName = "Default Pattern",
                        type = SettingType.ENUM,
                        description = "Default background pattern for new notes",
                        uiHint = UIHint.DROPDOWN,
                        defaultValue = BackgroundPattern.GRID.name,
                        options = BackgroundPattern.values().map { it.name },
                        localizedDisplayName = localized(I18nKeys.defaultPattern),
                        localizedDescription = localized(I18nKeys.defaultPatternDescription),
                        localizedOptions = mapOf(
                            BackgroundPattern.NONE.name to localized(I18nKeys.patternNone),
                            BackgroundPattern.LINES.name to localized(I18nKeys.patternLines),
                            BackgroundPattern.GRID.name to localized(I18nKeys.patternGrid),
                            BackgroundPattern.PDF.name to localized(I18nKeys.patternPdf),
                        ),
                    ),
                    SchemaEntry(
                        key = "defaultSpacing",
                        displayName = "Default Spacing (dp)",
                        type = SettingType.INTEGER,
                        description = "Default spacing for new notes",
                        uiHint = UIHint.SLIDER,
                        defaultValue = 40,
                        minimum = 20,
                        maximum = 100,
                        localizedDisplayName = localized(I18nKeys.defaultSpacing),
                        localizedDescription = localized(I18nKeys.defaultSpacingDescription),
                    ),
                    SchemaEntry(
                        key = "defaultLineColor",
                        displayName = "Default Line Color",
                        type = SettingType.ENUM,
                        description = "Default line color for new notes",
                        uiHint = UIHint.DROPDOWN,
                        defaultValue = "0xFFE0E0E0",
                        options = listOf("0xFFE0E0E0", "0xFFB2DFDB", "0xFFFFCDD2", "0xFFBBDEFB", "0xFFFFF9C4"),
                        localizedDisplayName = localized(I18nKeys.defaultLineColor),
                        localizedDescription = localized(I18nKeys.defaultLineColorDescription),
                    )
                )
            )
        )

        // Load initial defaults
        BackgroundSettings.defaultPattern = try {
            val name = kernel.getSettingOrDefault("defaultPattern", BackgroundPattern.GRID.name) as? String
            kernel.logI("Background Plugin loaded setting defaultPattern: $name")
            BackgroundPattern.valueOf(name ?: BackgroundPattern.GRID.name)
        } catch (e: Exception) {
            kernel.logE("Failed to load defaultPattern setting", e)
            BackgroundPattern.GRID
        }
        
        BackgroundSettings.defaultSpacing = try {
            val spacingVal = kernel.getSettingOrDefault("defaultSpacing", 40)
            kernel.logI("Background Plugin loaded setting defaultSpacing: $spacingVal")
            ((spacingVal as? Number) ?: 40).toFloat()
        } catch (e: Exception) {
            kernel.logE("Failed to load defaultSpacing setting", e)
            40f
        }
        
        BackgroundSettings.defaultLineColor = try {
            val colorStr = kernel.getSettingOrDefault("defaultLineColor", "0xFFE0E0E0") as? String
            kernel.logI("Background Plugin loaded setting defaultLineColor: $colorStr")
            colorStr?.removePrefix("0x")?.toLongOrNull(16) ?: 0xFFE0E0E0L
        } catch (e: Exception) {
            kernel.logE("Failed to load defaultLineColor setting", e)
            0xFFE0E0E0L
        }

        // Subscribe to changes
        kernel.onSettingChanged<String>("org.twonote.background", "defaultPattern") { name ->
            BackgroundSettings.defaultPattern = try {
                BackgroundPattern.valueOf(name ?: BackgroundPattern.GRID.name)
            } catch (e: Exception) {
                BackgroundPattern.GRID
            }
        }
        kernel.onSettingChanged<Int>("org.twonote.background", "defaultSpacing") { spacing ->
            BackgroundSettings.defaultSpacing = (spacing ?: 40).toFloat()
        }
        kernel.onSettingChanged<String>("org.twonote.background", "defaultLineColor") { colorStr ->
            BackgroundSettings.defaultLineColor = colorStr?.removePrefix("0x")?.toLongOrNull(16) ?: 0xFFE0E0E0L
        }

        kernel.sendRequest<LayerRegistrationResult>(
            targetNamespace = "org.twonote.editor",
            action = "registerLayer",
            payload = mapOf("plugin" to BackgroundLayerPlugin(kernel))
        )
    }
}

/**
 * BackgroundLayer implementation.
 */
class BackgroundLayer(
    instanceId: String,
    context: LayerContext,
    private val pluginKernel: TwoNoteKernel,
    initialState: BackgroundState = BackgroundState()
) : LayerInstance<BackgroundState>(
    pluginId = "org.twonote.background:background",
    layerType = LayerType.BACKGROUND,
    initialState = initialState,
    context = context
) {
    @Composable
    override fun Render() {
        val scrollOffset by context.scrollOffset.collectAsState()
        val panOffsetX by context.panOffsetX.collectAsState()
        val zoomScale by context.zoomScale.collectAsState()
        val density = LocalDensity.current.density
        val kernel = pluginKernel
        var pdfPages by remember(state.pdfPath) { mutableStateOf<List<ImageBitmap>>(emptyList()) }

        LaunchedEffect(state.pdfPath, state.pattern) {
            val path = state.pdfPath
            if (state.pattern == BackgroundPattern.PDF && !path.isNullOrBlank()) {
                val bytesResult = kernel.sendRequest<ByteArray>(
                    targetNamespace = "org.twonote.io",
                    action = "workspace.readBytes",
                    payload = FileOperation(path)
                )
                bytesResult.onSuccess { bytes ->
                    try {
                        pdfPages = PdfPageRenderer().renderPages(bytes)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            } else {
                pdfPages = emptyList()
            }
        }

        val logicalPageWidthDp = 800f

        val pdfAnchorsAndHeight = remember(state.pattern, pdfPages, density, zoomScale) {
            if (state.pattern == BackgroundPattern.PDF && pdfPages.isNotEmpty()) {
                val anchors = LinkedHashMap<String, LayoutAnchor>(pdfPages.size)
                var currentYDp = 0f
                pdfPages.forEachIndexed { index, page ->
                    val pageHeightDp = if (page.width > 0) {
                        logicalPageWidthDp * (page.height.toFloat() / page.width.toFloat())
                    } else {
                        1000f
                    }
                    anchors["pdf:page-$index"] = LayoutAnchor(
                        id = "pdf:page-$index",
                        topYDp = currentYDp,
                        heightDp = pageHeightDp,
                        index = index,
                        isFixedPage = true,
                    )
                    currentYDp += pageHeightDp
                }
                anchors to (currentYDp * density * zoomScale).toInt()
            } else {
                emptyMap<String, LayoutAnchor>() to 0
            }
        }

        LaunchedEffect(pdfAnchorsAndHeight) {
            val (anchors, totalHeight) = pdfAnchorsAndHeight
            context.reportAnchors(anchors)
            if (totalHeight > 0) {
                context.reportContentHeight(totalHeight)
            }
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            // Fill background color
            drawRect(color = Color(state.backgroundColor))

            if (state.pattern == BackgroundPattern.PDF && pdfPages.isNotEmpty()) {
                val pageWidthPx = logicalPageWidthDp * density * zoomScale
                val drawX = -(panOffsetX * density * zoomScale)
                var currentY = 0f
                for (page in pdfPages) {
                    val scale = pageWidthPx / page.width
                    val scaledHeight = page.height * scale
                    val drawY = currentY - scrollOffset
                    // Only draw pages that are visible in the viewport
                    if (drawY < size.height && drawY + scaledHeight > 0 &&
                        drawX < size.width && drawX + pageWidthPx > 0
                    ) {
                        drawImage(
                            image = page,
                            srcOffset = IntOffset.Zero,
                            srcSize = IntSize(page.width, page.height),
                            dstOffset = IntOffset(drawX.toInt(), drawY.toInt()),
                            dstSize = IntSize(pageWidthPx.toInt(), scaledHeight.toInt())
                        )
                    }
                    currentY += scaledHeight
                }
            } else if (state.pattern != BackgroundPattern.NONE && state.pattern != BackgroundPattern.PDF) {
                val spacingPx = (state.spacing * density * zoomScale).coerceAtLeast(4f)
                val color = Color(state.lineColor)
                val strokeWidth = 1f // thin, clean lines

                // Draw horizontal lines (scrolling)
                val startY = -((scrollOffset % spacingPx).let { if (it < 0f) it + spacingPx else it })
                var y = startY
                while (y < size.height) {
                    drawLine(
                        color = color,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = strokeWidth
                    )
                    y += spacingPx
                }

                // Draw vertical lines (panning)
                if (state.pattern == BackgroundPattern.GRID) {
                    val panPx = panOffsetX * density * zoomScale
                    val startX = -((panPx % spacingPx).let { if (it < 0f) it + spacingPx else it })
                    var x = startX
                    while (x < size.width) {
                        drawLine(
                            color = color,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = strokeWidth
                        )
                        x += spacingPx
                    }
                }
            }
        }
    }

    @Composable
    override fun ContextualToolbarUI() {
        CompositionLocalProvider(LocalAppKernel provides pluginKernel) {
        val translations = rememberPluginTranslations()
        var showPopup by remember { mutableStateOf(false) }

        Box {
            IconButton(onClick = { showPopup = !showPopup }) {
                AppSvgIcon(
                    name = "theme",
                    size = IconSize.MEDIUM,
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }

            if (showPopup) {
                Popup(
                    alignment = Alignment.TopStart,
                    offset = IntOffset(0, 50),
                    onDismissRequest = { showPopup = false },
                    properties = PopupProperties(
                        focusable = true,
                        dismissOnBackPress = true,
                        dismissOnClickOutside = true
                    )
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        tonalElevation = 6.dp,
                        shadowElevation = 10.dp,
                        modifier = Modifier
                            .padding(8.dp)
                            .width(280.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = translations[I18nKeys.backgroundPattern],
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            // Pattern Type Picker
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                BackgroundPattern.values().forEach { pattern ->
                                    val isSelected = state.pattern == pattern
                                    val patternLabel = when (pattern) {
                                        BackgroundPattern.NONE -> translations[I18nKeys.patternNone]
                                        BackgroundPattern.LINES -> translations[I18nKeys.patternLines]
                                        BackgroundPattern.GRID -> translations[I18nKeys.patternGrid]
                                        BackgroundPattern.PDF -> translations[I18nKeys.patternPdf]
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(
                                                if (isSelected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.surface
                                            )
                                            .border(
                                                width = 1.dp,
                                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                                shape = RoundedCornerShape(8.dp)
                                            )
                                            .clickable { state = state.copy(pattern = pattern) }
                                            .padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = patternLabel,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                            else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }

                            if (state.pattern == BackgroundPattern.PDF) {
                                var pdfFiles by remember { mutableStateOf<List<String>>(emptyList()) }
                                val kernel = LocalAppKernel.current

                                LaunchedEffect(Unit) {
                                    kernel.listFilesRecursive()
                                        .onSuccess { files ->
                                            pdfFiles = files.filter { it.endsWith(".pdf", ignoreCase = true) }
                                        }
                                }

                                Text(
                                    text = translations[I18nKeys.selectPdfBackground],
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                if (pdfFiles.isEmpty()) {
                                    Text(
                                        text = translations[I18nKeys.noPdfFilesFound],
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                } else {
                                    org.twonote.components.TwoNoteDropdown(
                                        title = translations[I18nKeys.pdfFile],
                                        items = pdfFiles,
                                        selectedItem = state.pdfPath,
                                        onItemSelected = { selected ->
                                            state = state.copy(pdfPath = selected)
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            } else if (state.pattern != BackgroundPattern.NONE) {
                                // Spacing Slider
                                Text(
                                    text = translations[I18nKeys.gridSpacing, state.spacing.toInt()],
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Slider(
                                    value = state.spacing,
                                    onValueChange = { state = state.copy(spacing = it) },
                                    valueRange = 20f..100f,
                                    modifier = Modifier.fillMaxWidth()
                                )

                                // Preset Colors
                                Text(
                                    text = translations[I18nKeys.lineColor],
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val colors = listOf(
                                        0xFFE0E0E0L, // Light Gray
                                        0xFFB2DFDBL, // Light Teal
                                        0xFFFFCDD2L, // Light Pink
                                        0xFFBBDEFBL, // Light Blue
                                        0xFFFFF9C4L  // Light Yellow
                                    )
                                    colors.forEach { colorVal ->
                                        val isColorSelected = state.lineColor == colorVal
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(Color(colorVal))
                                                .border(
                                                    width = if (isColorSelected) 3.dp else 1.dp,
                                                    color = if (isColorSelected) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.outlineVariant,
                                                    shape = CircleShape
                                                )
                                                .clickable { state = state.copy(lineColor = colorVal) }
                                        )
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
