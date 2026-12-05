package org.twonote.wasm

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

internal object UIDescriptorSerializer : KSerializer<UIDescriptor> {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override val descriptor: SerialDescriptor = JsonElement.serializer().descriptor

    override fun serialize(encoder: Encoder, value: UIDescriptor) {
        error("UIDescriptor serialization from Kotlin is not required")
    }

    override fun deserialize(decoder: Decoder): UIDescriptor {
        val jsonDecoder = decoder as JsonDecoder
        val root = jsonDecoder.decodeJsonElement().jsonObject

        val type = (root["type"] as? JsonPrimitive)?.content
            ?: error("Missing 'type' discriminator in UIDescriptor JSON")

        val cleanObject = JsonObject(root.filterKeys { it != "type" })

        return when (type) {
            "Button" -> json.decodeFromJsonElement(UIDescriptor.Button.serializer(), cleanObject)
            "Text" -> json.decodeFromJsonElement(UIDescriptor.Text.serializer(), cleanObject)
            "Input" -> json.decodeFromJsonElement(UIDescriptor.Input.serializer(), cleanObject)
            "Column" -> json.decodeFromJsonElement(UIDescriptor.Column.serializer(), cleanObject)
            "Row" -> json.decodeFromJsonElement(UIDescriptor.Row.serializer(), cleanObject)
            "LazyColumn" -> json.decodeFromJsonElement(UIDescriptor.LazyColumn.serializer(), cleanObject)
            "Card" -> json.decodeFromJsonElement(UIDescriptor.Card.serializer(), cleanObject)
            "Switch" -> json.decodeFromJsonElement(UIDescriptor.Switch.serializer(), cleanObject)
            "Slider" -> json.decodeFromJsonElement(UIDescriptor.Slider.serializer(), cleanObject)
            "Dropdown" -> json.decodeFromJsonElement(UIDescriptor.Dropdown.serializer(), cleanObject)
            "Icon" -> json.decodeFromJsonElement(UIDescriptor.Icon.serializer(), cleanObject)
            "IconButton" -> json.decodeFromJsonElement(UIDescriptor.IconButton.serializer(), cleanObject)
            "Spacer" -> json.decodeFromJsonElement(UIDescriptor.Spacer.serializer(), cleanObject)
            "Divider" -> json.decodeFromJsonElement(UIDescriptor.Divider.serializer(), cleanObject)
            "Canvas" -> json.decodeFromJsonElement(UIDescriptor.Canvas.serializer(), cleanObject)
            "Box" -> json.decodeFromJsonElement(UIDescriptor.Box.serializer(), cleanObject)
            "Grid" -> json.decodeFromJsonElement(UIDescriptor.Grid.serializer(), cleanObject)
            "Tabs" -> json.decodeFromJsonElement(UIDescriptor.Tabs.serializer(), cleanObject)
            "Expandable" -> json.decodeFromJsonElement(UIDescriptor.Expandable.serializer(), cleanObject)
            "Checkbox" -> json.decodeFromJsonElement(UIDescriptor.Checkbox.serializer(), cleanObject)
            "ChipGroup" -> json.decodeFromJsonElement(UIDescriptor.ChipGroup.serializer(), cleanObject)
            "Progress" -> json.decodeFromJsonElement(UIDescriptor.Progress.serializer(), cleanObject)
            "ListItem" -> json.decodeFromJsonElement(UIDescriptor.ListItem.serializer(), cleanObject)
            "Banner" -> json.decodeFromJsonElement(UIDescriptor.Banner.serializer(), cleanObject)
            "CodeBlock" -> json.decodeFromJsonElement(UIDescriptor.CodeBlock.serializer(), cleanObject)
            "Badge" -> json.decodeFromJsonElement(UIDescriptor.Badge.serializer(), cleanObject)
            "Dialog" -> json.decodeFromJsonElement(UIDescriptor.Dialog.serializer(), cleanObject)
            else -> error("Unknown UIDescriptor type: $type")
        }
    }
}

@Serializable
enum class TextRole {
    HEADLINE,
    TITLE,
    BODY,
    LABEL,
}

@Serializable
enum class IconSizeRole {
    TINY,
    XS,
    SMALL,
    MEDIUM,
    LARGE_DESKTOP,
    LARGE_MOBILE,
}

@Serializable
enum class ColorRole {
    PRIMARY,
    ON_PRIMARY,
    SURFACE,
    ON_SURFACE,
    ON_SURFACE_VARIANT,
    ERROR,
    SURFACE_VARIANT,
    PRIMARY_CONTAINER,
    ON_PRIMARY_CONTAINER,
    SECONDARY,
    SECONDARY_CONTAINER,
    OUTLINE,
}

@Serializable
enum class ButtonVariant {
    FILLED,
    OUTLINED,
    TEXT,
    TONAL,
    DANGER,
}

@Serializable
enum class KeyboardTypeRole {
    TEXT,
    NUMBER,
    EMAIL,
    URI,
}

@Serializable
enum class ProgressVariant {
    LINEAR,
    CIRCULAR,
}

@Serializable
enum class BannerSeverity {
    INFO,
    SUCCESS,
    WARNING,
    ERROR,
}

@Serializable
enum class AlignmentRole {
    START,
    CENTER,
    END,
    TOP_START,
    TOP_CENTER,
    TOP_END,
    BOTTOM_START,
    BOTTOM_CENTER,
    BOTTOM_END,
}

@Serializable
data class NodeStyle(
    @SerialName("width_dp")
    val widthDp: Int? = null,
    @SerialName("height_dp")
    val heightDp: Int? = null,
    @SerialName("fill_max_width")
    val fillMaxWidth: Boolean = false,
    @SerialName("fill_max_height")
    val fillMaxHeight: Boolean = false,
    val weight: Float? = null,
    @SerialName("padding_dp")
    val paddingDp: Int? = null,
    val background: ColorRole? = null,
    @SerialName("corner_radius_dp")
    val cornerRadiusDp: Int? = null,
    @SerialName("border_color")
    val borderColor: ColorRole? = null,
    val scrollable: Boolean = false,
)

@Serializable
data class Point2D(
    val x: Float,
    val y: Float,
)

@Serializable
data class TabItem(
    val label: String,
    val icon: String? = null,
    val content: UIDescriptor,
)

@Serializable
data class ChipItem(
    val id: String,
    val label: String,
    val selected: Boolean = false,
    val icon: String? = null,
)

@Serializable
sealed class DrawCommand {
    @Serializable
    @SerialName("Line")
    data class Line(
        val x1: Float,
        val y1: Float,
        val x2: Float,
        val y2: Float,
        val strokeWidth: Float = 2f,
        val colorHex: Long? = null,
        val colorRole: ColorRole = ColorRole.ON_SURFACE,
    ) : DrawCommand()

    @Serializable
    @SerialName("Rect")
    data class Rect(
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val strokeWidth: Float = 0f,
        val colorHex: Long? = null,
        val colorRole: ColorRole = ColorRole.PRIMARY,
    ) : DrawCommand()

    @Serializable
    @SerialName("Circle")
    data class Circle(
        val cx: Float,
        val cy: Float,
        val radius: Float,
        val strokeWidth: Float = 0f,
        val colorHex: Long? = null,
        val colorRole: ColorRole = ColorRole.PRIMARY,
    ) : DrawCommand()

    @Serializable
    @SerialName("RoundRect")
    data class RoundRect(
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        @SerialName("radius_x")
        val radiusX: Float = 8f,
        @SerialName("radius_y")
        val radiusY: Float = 8f,
        val strokeWidth: Float = 0f,
        val colorHex: Long? = null,
        val colorRole: ColorRole = ColorRole.PRIMARY,
    ) : DrawCommand()

    @Serializable
    @SerialName("Arc")
    data class Arc(
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        @SerialName("start_angle")
        val startAngle: Float,
        @SerialName("sweep_angle")
        val sweepAngle: Float,
        @SerialName("use_center")
        val useCenter: Boolean = false,
        val strokeWidth: Float = 0f,
        val colorHex: Long? = null,
        val colorRole: ColorRole = ColorRole.PRIMARY,
    ) : DrawCommand()

    @Serializable
    @SerialName("Path")
    data class Path(
        val points: List<Point2D> = emptyList(),
        val closed: Boolean = false,
        val strokeWidth: Float = 2f,
        val colorHex: Long? = null,
        val colorRole: ColorRole = ColorRole.PRIMARY,
    ) : DrawCommand()

    @Serializable
    @SerialName("Text")
    data class Text(
        val text: String,
        val x: Float,
        val y: Float,
        @SerialName("font_size_sp")
        val fontSizeSp: Float = 14f,
        val colorHex: Long? = null,
        val colorRole: ColorRole = ColorRole.ON_SURFACE,
    ) : DrawCommand()
}

@Serializable(with = UIDescriptorSerializer::class)
sealed class UIDescriptor {
    abstract val id: String
    abstract val style: NodeStyle?

    @Serializable
    data class Button(
        override val id: String,
        val label: String,
        val enabled: Boolean = true,
        @SerialName("action_id")
        val actionId: String? = null,
        val variant: ButtonVariant = ButtonVariant.FILLED,
        @SerialName("leading_icon")
        val leadingIcon: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Text(
        override val id: String,
        val content: String,
        val bold: Boolean = false,
        val role: TextRole = TextRole.BODY,
        @SerialName("color_role")
        val colorRole: ColorRole = ColorRole.ON_SURFACE,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Input(
        override val id: String,
        val value: String = "",
        val placeholder: String = "",
        val label: String? = null,
        @SerialName("on_change_action_id")
        val onChangeActionId: String? = null,
        val multiline: Boolean = false,
        @SerialName("max_lines")
        val maxLines: Int = 1,
        @SerialName("is_error")
        val isError: Boolean = false,
        @SerialName("error_text")
        val errorText: String? = null,
        @SerialName("read_only")
        val readOnly: Boolean = false,
        @SerialName("keyboard_type")
        val keyboardType: KeyboardTypeRole = KeyboardTypeRole.TEXT,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Column(
        override val id: String,
        val children: List<UIDescriptor> = emptyList(),
        val spacingDp: Int = 8,
        val alignment: AlignmentRole = AlignmentRole.START,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Row(
        override val id: String,
        val children: List<UIDescriptor> = emptyList(),
        val spacingDp: Int = 8,
        val alignment: AlignmentRole = AlignmentRole.CENTER,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class LazyColumn(
        override val id: String,
        val children: List<UIDescriptor> = emptyList(),
        val spacingDp: Int = 8,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Card(
        override val id: String,
        val children: List<UIDescriptor> = emptyList(),
        @SerialName("action_id")
        val actionId: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Switch(
        override val id: String,
        val checked: Boolean = false,
        val label: String? = null,
        @SerialName("action_id")
        val actionId: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Slider(
        override val id: String,
        val value: Float = 0f,
        val min: Float = 0f,
        val max: Float = 1f,
        @SerialName("action_id")
        val actionId: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Dropdown(
        override val id: String,
        val selected: String = "",
        val options: List<String> = emptyList(),
        val label: String? = null,
        @SerialName("action_id")
        val actionId: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Icon(
        override val id: String,
        val name: String,
        val size: IconSizeRole = IconSizeRole.MEDIUM,
        @SerialName("color_role")
        val colorRole: ColorRole = ColorRole.ON_SURFACE,
        @SerialName("content_description")
        val contentDescription: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class IconButton(
        override val id: String,
        val name: String,
        val size: IconSizeRole = IconSizeRole.MEDIUM,
        @SerialName("color_role")
        val colorRole: ColorRole = ColorRole.ON_SURFACE,
        @SerialName("content_description")
        val contentDescription: String = name,
        @SerialName("action_id")
        val actionId: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Spacer(
        override val id: String,
        val widthDp: Int = 0,
        val heightDp: Int = 8,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Divider(
        override val id: String,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Canvas(
        override val id: String,
        val widthDp: Int? = null,
        val heightDp: Int = 200,
        val commands: List<DrawCommand> = emptyList(),
        @SerialName("content_description")
        val contentDescription: String? = null,
        @SerialName("on_tap_action_id")
        val onTapActionId: String? = null,
        @SerialName("on_drag_action_id")
        val onDragActionId: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Box(
        override val id: String,
        val children: List<UIDescriptor> = emptyList(),
        @SerialName("content_alignment")
        val contentAlignment: AlignmentRole = AlignmentRole.TOP_START,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Grid(
        override val id: String,
        val children: List<UIDescriptor> = emptyList(),
        val columns: Int = 2,
        @SerialName("min_cell_width_dp")
        val minCellWidthDp: Int? = null,
        @SerialName("spacing_dp")
        val spacingDp: Int = 8,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Tabs(
        override val id: String,
        @SerialName("selected_index")
        val selectedIndex: Int = 0,
        val tabs: List<TabItem> = emptyList(),
        @SerialName("action_id")
        val actionId: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Expandable(
        override val id: String,
        val title: String,
        val expanded: Boolean = false,
        val children: List<UIDescriptor> = emptyList(),
        @SerialName("action_id")
        val actionId: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Checkbox(
        override val id: String,
        val checked: Boolean = false,
        val label: String? = null,
        val enabled: Boolean = true,
        @SerialName("action_id")
        val actionId: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class ChipGroup(
        override val id: String,
        val chips: List<ChipItem> = emptyList(),
        @SerialName("multi_select")
        val multiSelect: Boolean = false,
        @SerialName("action_id")
        val actionId: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Progress(
        override val id: String,
        val value: Float? = null,
        val variant: ProgressVariant = ProgressVariant.LINEAR,
        val label: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class ListItem(
        override val id: String,
        val title: String,
        val subtitle: String? = null,
        @SerialName("leading_icon")
        val leadingIcon: String? = null,
        @SerialName("trailing_text")
        val trailingText: String? = null,
        @SerialName("trailing_icon")
        val trailingIcon: String? = null,
        @SerialName("action_id")
        val actionId: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Banner(
        override val id: String,
        val title: String? = null,
        val message: String,
        val severity: BannerSeverity = BannerSeverity.INFO,
        @SerialName("dismiss_action_id")
        val dismissActionId: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class CodeBlock(
        override val id: String,
        val code: String,
        val language: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Badge(
        override val id: String,
        val text: String,
        @SerialName("color_role")
        val colorRole: ColorRole = ColorRole.PRIMARY_CONTAINER,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()

    @Serializable
    data class Dialog(
        override val id: String,
        val open: Boolean = true,
        val title: String,
        val children: List<UIDescriptor> = emptyList(),
        @SerialName("confirm_label")
        val confirmLabel: String? = null,
        @SerialName("dismiss_label")
        val dismissLabel: String? = null,
        @SerialName("confirm_action_id")
        val confirmActionId: String? = null,
        @SerialName("dismiss_action_id")
        val dismissActionId: String? = null,
        override val style: NodeStyle? = null,
    ) : UIDescriptor()
}
