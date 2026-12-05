use serde::{Deserialize, Serialize};
use std::sync::{LazyLock, Mutex};

use crate::ffi;

const ACTION_SEPARATOR: &str = "::";

/// Slot where a UI component can be positioned in the editor.
/// Multiple components can coexist in the same slot.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub enum Slot {
    LeftSidebar,
    RightSidebar,
    Main,
    Dialog(String),
    Floating,
    ToolbarTop,
    ToolbarBottom,
    CompactTopBarLeft,
    CompactTopBarRight,
    Root,
}

impl Slot {
    pub fn as_str(&self) -> &str {
        match self {
            Slot::LeftSidebar => "core:left-sidebar",
            Slot::RightSidebar => "core:right-sidebar",
            Slot::Main => "center",
            Slot::Dialog(_) => "core:popup",
            Slot::Floating => "core:popup",
            Slot::ToolbarTop => "toolbarTop",
            Slot::ToolbarBottom => "toolbarBottom",
            Slot::CompactTopBarLeft => "compactTopBarLeft",
            Slot::CompactTopBarRight => "compactTopBarRight",
            Slot::Root => "root",
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum TextRole {
    Headline,
    Title,
    Body,
    Label,
}

impl Default for TextRole {
    fn default() -> Self { Self::Body }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum IconSizeRole {
    Tiny,
    Xs,
    Small,
    Medium,
    LargeDesktop,
    LargeMobile,
}

impl Default for IconSizeRole {
    fn default() -> Self { Self::Medium }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ColorRole {
    Primary,
    OnPrimary,
    Surface,
    OnSurface,
    OnSurfaceVariant,
    Error,
    SurfaceVariant,
    PrimaryContainer,
    OnPrimaryContainer,
    Secondary,
    SecondaryContainer,
    Outline,
}

impl Default for ColorRole {
    fn default() -> Self { Self::OnSurface }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ButtonVariant {
    Filled,
    Outlined,
    Text,
    Tonal,
    Danger,
}

impl Default for ButtonVariant {
    fn default() -> Self { Self::Filled }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum KeyboardTypeRole {
    Text,
    Number,
    Email,
    Uri,
}

impl Default for KeyboardTypeRole {
    fn default() -> Self { Self::Text }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ProgressVariant {
    Linear,
    Circular,
}

impl Default for ProgressVariant {
    fn default() -> Self { Self::Linear }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum BannerSeverity {
    Info,
    Success,
    Warning,
    Error,
}

impl Default for BannerSeverity {
    fn default() -> Self { Self::Info }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum AlignmentRole {
    Start,
    Center,
    End,
    TopStart,
    TopCenter,
    TopEnd,
    BottomStart,
    BottomCenter,
    BottomEnd,
}

impl Default for AlignmentRole {
    fn default() -> Self { Self::Start }
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct NodeStyle {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub width_dp: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub height_dp: Option<i32>,
    #[serde(default)]
    pub fill_max_width: bool,
    #[serde(default)]
    pub fill_max_height: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub weight: Option<f32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub padding_dp: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub background: Option<ColorRole>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub corner_radius_dp: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub border_color: Option<ColorRole>,
    #[serde(default)]
    pub scrollable: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Point2D {
    pub x: f32,
    pub y: f32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TabItem {
    pub label: String,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub icon: Option<String>,
    pub content: UiNode,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChipItem {
    pub id: String,
    pub label: String,
    #[serde(default)]
    pub selected: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub icon: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "type")]
pub enum DrawCommand {
    Line {
        x1: f32,
        y1: f32,
        x2: f32,
        y2: f32,
        #[serde(default = "default_stroke")]
        #[serde(rename = "strokeWidth")]
        stroke_width: f32,
        #[serde(skip_serializing_if = "Option::is_none")]
        #[serde(rename = "colorHex")]
        color_hex: Option<i64>,
        #[serde(default)]
        #[serde(rename = "colorRole")]
        color_role: ColorRole,
    },
    Rect {
        x: f32,
        y: f32,
        width: f32,
        height: f32,
        #[serde(default)]
        #[serde(rename = "strokeWidth")]
        stroke_width: f32,
        #[serde(skip_serializing_if = "Option::is_none")]
        #[serde(rename = "colorHex")]
        color_hex: Option<i64>,
        #[serde(default)]
        #[serde(rename = "colorRole")]
        color_role: ColorRole,
    },
    Circle {
        cx: f32,
        cy: f32,
        radius: f32,
        #[serde(default)]
        #[serde(rename = "strokeWidth")]
        stroke_width: f32,
        #[serde(skip_serializing_if = "Option::is_none")]
        #[serde(rename = "colorHex")]
        color_hex: Option<i64>,
        #[serde(default)]
        #[serde(rename = "colorRole")]
        color_role: ColorRole,
    },
    RoundRect {
        x: f32,
        y: f32,
        width: f32,
        height: f32,
        #[serde(default = "default_corner_radius")]
        radius_x: f32,
        #[serde(default = "default_corner_radius")]
        radius_y: f32,
        #[serde(default)]
        #[serde(rename = "strokeWidth")]
        stroke_width: f32,
        #[serde(skip_serializing_if = "Option::is_none")]
        #[serde(rename = "colorHex")]
        color_hex: Option<i64>,
        #[serde(default)]
        #[serde(rename = "colorRole")]
        color_role: ColorRole,
    },
    Arc {
        x: f32,
        y: f32,
        width: f32,
        height: f32,
        start_angle: f32,
        sweep_angle: f32,
        #[serde(default)]
        use_center: bool,
        #[serde(default)]
        #[serde(rename = "strokeWidth")]
        stroke_width: f32,
        #[serde(skip_serializing_if = "Option::is_none")]
        #[serde(rename = "colorHex")]
        color_hex: Option<i64>,
        #[serde(default)]
        #[serde(rename = "colorRole")]
        color_role: ColorRole,
    },
    Path {
        #[serde(default)]
        points: Vec<Point2D>,
        #[serde(default)]
        closed: bool,
        #[serde(default = "default_stroke")]
        #[serde(rename = "strokeWidth")]
        stroke_width: f32,
        #[serde(skip_serializing_if = "Option::is_none")]
        #[serde(rename = "colorHex")]
        color_hex: Option<i64>,
        #[serde(default)]
        #[serde(rename = "colorRole")]
        color_role: ColorRole,
    },
    Text {
        text: String,
        x: f32,
        y: f32,
        #[serde(default = "default_font_size")]
        font_size_sp: f32,
        #[serde(skip_serializing_if = "Option::is_none")]
        #[serde(rename = "colorHex")]
        color_hex: Option<i64>,
        #[serde(default)]
        #[serde(rename = "colorRole")]
        color_role: ColorRole,
    },
}

fn default_stroke() -> f32 { 2.0 }
fn default_corner_radius() -> f32 { 8.0 }
fn default_font_size() -> f32 { 14.0 }
fn default_spacing() -> i32 { 8 }
fn default_canvas_height() -> i32 { 200 }
fn default_spacer_height() -> i32 { 8 }
fn default_slider_max() -> f32 { 1.0 }
fn default_max_lines() -> i32 { 1 }
fn default_grid_columns() -> i32 { 2 }
fn default_row_alignment() -> AlignmentRole { AlignmentRole::Center }
fn default_box_alignment() -> AlignmentRole { AlignmentRole::TopStart }

/// A UI tree node sent to the host for rendering.
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(tag = "type")]
pub enum UiNode {
    Button {
        id: String,
        label: String,
        #[serde(default = "default_enabled")]
        enabled: bool,
        #[serde(skip_serializing_if = "Option::is_none")]
        action_id: Option<String>,
        #[serde(default)]
        variant: ButtonVariant,
        #[serde(skip_serializing_if = "Option::is_none")]
        leading_icon: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Text {
        id: String,
        content: String,
        #[serde(default)]
        bold: bool,
        #[serde(default)]
        role: TextRole,
        #[serde(default)]
        color_role: ColorRole,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Input {
        id: String,
        #[serde(default)]
        value: String,
        placeholder: String,
        #[serde(skip_serializing_if = "Option::is_none")]
        label: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        on_change_action_id: Option<String>,
        #[serde(default)]
        multiline: bool,
        #[serde(default = "default_max_lines")]
        max_lines: i32,
        #[serde(default)]
        is_error: bool,
        #[serde(skip_serializing_if = "Option::is_none")]
        error_text: Option<String>,
        #[serde(default)]
        read_only: bool,
        #[serde(default)]
        keyboard_type: KeyboardTypeRole,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Column {
        id: String,
        #[serde(default = "default_spacing")]
        #[serde(rename = "spacingDp")]
        spacing_dp: i32,
        #[serde(default)]
        children: Vec<UiNode>,
        #[serde(default)]
        alignment: AlignmentRole,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Row {
        id: String,
        #[serde(default = "default_spacing")]
        #[serde(rename = "spacingDp")]
        spacing_dp: i32,
        #[serde(default)]
        children: Vec<UiNode>,
        #[serde(default = "default_row_alignment")]
        alignment: AlignmentRole,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    LazyColumn {
        id: String,
        #[serde(default = "default_spacing")]
        #[serde(rename = "spacingDp")]
        spacing_dp: i32,
        #[serde(default)]
        children: Vec<UiNode>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Card {
        id: String,
        #[serde(default)]
        children: Vec<UiNode>,
        #[serde(skip_serializing_if = "Option::is_none")]
        action_id: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Switch {
        id: String,
        #[serde(default)]
        checked: bool,
        #[serde(skip_serializing_if = "Option::is_none")]
        label: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        action_id: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Slider {
        id: String,
        #[serde(default)]
        value: f32,
        #[serde(default)]
        min: f32,
        #[serde(default = "default_slider_max")]
        max: f32,
        #[serde(skip_serializing_if = "Option::is_none")]
        action_id: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Dropdown {
        id: String,
        #[serde(default)]
        selected: String,
        #[serde(default)]
        options: Vec<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        label: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        action_id: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Icon {
        id: String,
        name: String,
        #[serde(default)]
        size: IconSizeRole,
        #[serde(default)]
        color_role: ColorRole,
        #[serde(skip_serializing_if = "Option::is_none")]
        content_description: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    IconButton {
        id: String,
        name: String,
        #[serde(default)]
        size: IconSizeRole,
        #[serde(default)]
        color_role: ColorRole,
        content_description: String,
        #[serde(skip_serializing_if = "Option::is_none")]
        action_id: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Spacer {
        id: String,
        #[serde(default)]
        #[serde(rename = "widthDp")]
        width_dp: i32,
        #[serde(default = "default_spacer_height")]
        #[serde(rename = "heightDp")]
        height_dp: i32,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Divider {
        id: String,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Canvas {
        id: String,
        #[serde(skip_serializing_if = "Option::is_none")]
        #[serde(rename = "widthDp")]
        width_dp: Option<i32>,
        #[serde(default = "default_canvas_height")]
        #[serde(rename = "heightDp")]
        height_dp: i32,
        #[serde(default)]
        commands: Vec<DrawCommand>,
        #[serde(skip_serializing_if = "Option::is_none")]
        content_description: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        on_tap_action_id: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        on_drag_action_id: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Box {
        id: String,
        #[serde(default)]
        children: Vec<UiNode>,
        #[serde(default = "default_box_alignment")]
        content_alignment: AlignmentRole,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Grid {
        id: String,
        #[serde(default)]
        children: Vec<UiNode>,
        #[serde(default = "default_grid_columns")]
        columns: i32,
        #[serde(skip_serializing_if = "Option::is_none")]
        min_cell_width_dp: Option<i32>,
        #[serde(default = "default_spacing")]
        spacing_dp: i32,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Tabs {
        id: String,
        #[serde(default)]
        selected_index: i32,
        #[serde(default)]
        tabs: Vec<TabItem>,
        #[serde(skip_serializing_if = "Option::is_none")]
        action_id: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Expandable {
        id: String,
        title: String,
        #[serde(default)]
        expanded: bool,
        #[serde(default)]
        children: Vec<UiNode>,
        #[serde(skip_serializing_if = "Option::is_none")]
        action_id: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Checkbox {
        id: String,
        #[serde(default)]
        checked: bool,
        #[serde(skip_serializing_if = "Option::is_none")]
        label: Option<String>,
        #[serde(default = "default_enabled")]
        enabled: bool,
        #[serde(skip_serializing_if = "Option::is_none")]
        action_id: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    ChipGroup {
        id: String,
        #[serde(default)]
        chips: Vec<ChipItem>,
        #[serde(default)]
        multi_select: bool,
        #[serde(skip_serializing_if = "Option::is_none")]
        action_id: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Progress {
        id: String,
        #[serde(skip_serializing_if = "Option::is_none")]
        value: Option<f32>,
        #[serde(default)]
        variant: ProgressVariant,
        #[serde(skip_serializing_if = "Option::is_none")]
        label: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    ListItem {
        id: String,
        title: String,
        #[serde(skip_serializing_if = "Option::is_none")]
        subtitle: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        leading_icon: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        trailing_text: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        trailing_icon: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        action_id: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Banner {
        id: String,
        #[serde(skip_serializing_if = "Option::is_none")]
        title: Option<String>,
        message: String,
        #[serde(default)]
        severity: BannerSeverity,
        #[serde(skip_serializing_if = "Option::is_none")]
        dismiss_action_id: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    CodeBlock {
        id: String,
        code: String,
        #[serde(skip_serializing_if = "Option::is_none")]
        language: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Badge {
        id: String,
        text: String,
        #[serde(default = "default_badge_color")]
        color_role: ColorRole,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
    Dialog {
        id: String,
        #[serde(default = "default_enabled")]
        open: bool,
        title: String,
        #[serde(default)]
        children: Vec<UiNode>,
        #[serde(skip_serializing_if = "Option::is_none")]
        confirm_label: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        dismiss_label: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        confirm_action_id: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        dismiss_action_id: Option<String>,
        #[serde(skip_serializing_if = "Option::is_none")]
        style: Option<NodeStyle>,
    },
}

fn default_enabled() -> bool { true }
fn default_badge_color() -> ColorRole { ColorRole::PrimaryContainer }

/// A UI component that can be rendered in a slot.
///
/// Implement this trait on a struct that holds your component's state.
/// Multiple components can be launched into the same slot.
pub trait UiComponent: Send {
    /// Called once when the component is first launched.
    fn init(&mut self) {}
    /// Build the UI tree for the current state.
    /// Action IDs should be plain (no prefix); the SDK will prefix them
    /// with a unique component ID for routing.
    fn render(&self) -> UiNode;
    /// Handle an action from a rendered UI element.
    /// The `action_id` is the plain action (prefix already stripped).
    fn on_action(&mut self, action_id: &str, _payload: Option<&str>);
}

// ---------------------------------------------------------------------------
// Component ID generation
// ---------------------------------------------------------------------------

static COMPONENT_COUNTER: Mutex<u64> = Mutex::new(0);

fn next_component_id() -> String {
    let mut counter = COMPONENT_COUNTER.lock().unwrap();
    let id = *counter;
    *counter += 1;
    format!("c{}", id)
}

// ---------------------------------------------------------------------------
// UI Builder
// ---------------------------------------------------------------------------

static NODE_COUNTER: Mutex<u64> = Mutex::new(0);

fn reset_node_counter() {
    *NODE_COUNTER.lock().unwrap() = 0;
}

fn next_node_id(prefix: &str) -> String {
    let mut counter = NODE_COUNTER.lock().unwrap();
    let id = *counter;
    *counter += 1;
    format!("{}_{}", prefix, id)
}

/// Builder for constructing UI trees ergonomically.
pub struct UiBuilder(UiNode);

impl UiBuilder {
    pub fn button(label: impl Into<String>) -> Self {
        UiBuilder(UiNode::Button {
            id: next_node_id("button"),
            label: label.into(),
            enabled: true,
            action_id: None,
            variant: ButtonVariant::Filled,
            leading_icon: None,
            style: None,
        })
    }

    pub fn text(content: impl Into<String>) -> Self {
        UiBuilder(UiNode::Text {
            id: next_node_id("text"),
            content: content.into(),
            bold: false,
            role: TextRole::Body,
            color_role: ColorRole::OnSurface,
            style: None,
        })
    }

    pub fn input(placeholder: impl Into<String>) -> Self {
        UiBuilder(UiNode::Input {
            id: next_node_id("input"),
            value: String::new(),
            placeholder: placeholder.into(),
            label: None,
            on_change_action_id: None,
            multiline: false,
            max_lines: 1,
            is_error: false,
            error_text: None,
            read_only: false,
            keyboard_type: KeyboardTypeRole::Text,
            style: None,
        })
    }

    pub fn column() -> Self {
        UiBuilder(UiNode::Column {
            id: next_node_id("column"),
            spacing_dp: 8,
            children: Vec::new(),
            alignment: AlignmentRole::Start,
            style: None,
        })
    }

    pub fn row() -> Self {
        UiBuilder(UiNode::Row {
            id: next_node_id("row"),
            spacing_dp: 8,
            children: Vec::new(),
            alignment: AlignmentRole::Center,
            style: None,
        })
    }

    pub fn lazy_column() -> Self {
        UiBuilder(UiNode::LazyColumn {
            id: next_node_id("lazy_column"),
            spacing_dp: 8,
            children: Vec::new(),
            style: None,
        })
    }

    pub fn card() -> Self {
        UiBuilder(UiNode::Card {
            id: next_node_id("card"),
            children: Vec::new(),
            action_id: None,
            style: None,
        })
    }

    pub fn icon_button(name: impl Into<String>, content_description: impl Into<String>) -> Self {
        UiBuilder(UiNode::IconButton {
            id: next_node_id("icon_btn"),
            name: name.into(),
            size: IconSizeRole::Medium,
            color_role: ColorRole::OnSurface,
            content_description: content_description.into(),
            action_id: None,
            style: None,
        })
    }

    pub fn switch(checked: bool, label: Option<String>) -> Self {
        UiBuilder(UiNode::Switch {
            id: next_node_id("switch"),
            checked,
            label,
            action_id: None,
            style: None,
        })
    }

    pub fn r#box() -> Self {
        UiBuilder(UiNode::Box {
            id: next_node_id("box"),
            children: Vec::new(),
            content_alignment: AlignmentRole::TopStart,
            style: None,
        })
    }

    pub fn grid(columns: i32) -> Self {
        UiBuilder(UiNode::Grid {
            id: next_node_id("grid"),
            children: Vec::new(),
            columns: columns.max(1),
            min_cell_width_dp: None,
            spacing_dp: 8,
            style: None,
        })
    }

    pub fn tabs(selected_index: i32, tabs: Vec<TabItem>) -> Self {
        UiBuilder(UiNode::Tabs {
            id: next_node_id("tabs"),
            selected_index,
            tabs,
            action_id: None,
            style: None,
        })
    }

    pub fn expandable(title: impl Into<String>, expanded: bool) -> Self {
        UiBuilder(UiNode::Expandable {
            id: next_node_id("expandable"),
            title: title.into(),
            expanded,
            children: Vec::new(),
            action_id: None,
            style: None,
        })
    }

    pub fn checkbox(checked: bool, label: Option<String>) -> Self {
        UiBuilder(UiNode::Checkbox {
            id: next_node_id("checkbox"),
            checked,
            label,
            enabled: true,
            action_id: None,
            style: None,
        })
    }

    pub fn chip_group(chips: Vec<ChipItem>, multi_select: bool) -> Self {
        UiBuilder(UiNode::ChipGroup {
            id: next_node_id("chips"),
            chips,
            multi_select,
            action_id: None,
            style: None,
        })
    }

    pub fn progress_linear(value: Option<f32>) -> Self {
        UiBuilder(UiNode::Progress {
            id: next_node_id("progress"),
            value,
            variant: ProgressVariant::Linear,
            label: None,
            style: None,
        })
    }

    pub fn progress_circular(value: Option<f32>) -> Self {
        UiBuilder(UiNode::Progress {
            id: next_node_id("progress"),
            value,
            variant: ProgressVariant::Circular,
            label: None,
            style: None,
        })
    }

    pub fn list_item(title: impl Into<String>) -> Self {
        UiBuilder(UiNode::ListItem {
            id: next_node_id("list_item"),
            title: title.into(),
            subtitle: None,
            leading_icon: None,
            trailing_text: None,
            trailing_icon: None,
            action_id: None,
            style: None,
        })
    }

    pub fn banner(message: impl Into<String>, severity: BannerSeverity) -> Self {
        UiBuilder(UiNode::Banner {
            id: next_node_id("banner"),
            title: None,
            message: message.into(),
            severity,
            dismiss_action_id: None,
            style: None,
        })
    }

    pub fn code_block(code: impl Into<String>, language: Option<String>) -> Self {
        UiBuilder(UiNode::CodeBlock {
            id: next_node_id("code"),
            code: code.into(),
            language,
            style: None,
        })
    }

    pub fn badge(text: impl Into<String>) -> Self {
        UiBuilder(UiNode::Badge {
            id: next_node_id("badge"),
            text: text.into(),
            color_role: ColorRole::PrimaryContainer,
            style: None,
        })
    }

    pub fn dialog(title: impl Into<String>, open: bool) -> Self {
        UiBuilder(UiNode::Dialog {
            id: next_node_id("dialog"),
            open,
            title: title.into(),
            children: Vec::new(),
            confirm_label: None,
            dismiss_label: None,
            confirm_action_id: None,
            dismiss_action_id: None,
            style: None,
        })
    }

    pub fn canvas(height_dp: i32, commands: Vec<DrawCommand>) -> Self {
        UiBuilder(UiNode::Canvas {
            id: next_node_id("canvas"),
            width_dp: None,
            height_dp,
            commands,
            content_description: None,
            on_tap_action_id: None,
            on_drag_action_id: None,
            style: None,
        })
    }

    pub fn child(mut self, child: UiBuilder) -> Self {
        match &mut self.0 {
            UiNode::Column { children, .. }
            | UiNode::Row { children, .. }
            | UiNode::LazyColumn { children, .. }
            | UiNode::Card { children, .. }
            | UiNode::Box { children, .. }
            | UiNode::Grid { children, .. }
            | UiNode::Expandable { children, .. }
            | UiNode::Dialog { children, .. } => children.push(child.0),
            _ => {}
        }
        self
    }

    pub fn on_click(mut self, action: impl Into<String>) -> Self {
        match &mut self.0 {
            UiNode::Button { action_id, .. }
            | UiNode::Card { action_id, .. }
            | UiNode::IconButton { action_id, .. }
            | UiNode::Switch { action_id, .. }
            | UiNode::Dropdown { action_id, .. }
            | UiNode::Slider { action_id, .. }
            | UiNode::Tabs { action_id, .. }
            | UiNode::Expandable { action_id, .. }
            | UiNode::Checkbox { action_id, .. }
            | UiNode::ChipGroup { action_id, .. }
            | UiNode::ListItem { action_id, .. } => *action_id = Some(action.into()),
            _ => {}
        }
        self
    }

    pub fn on_tap(mut self, action: impl Into<String>) -> Self {
        if let UiNode::Canvas { on_tap_action_id, .. } = &mut self.0 {
            *on_tap_action_id = Some(action.into());
        }
        self
    }

    pub fn on_drag(mut self, action: impl Into<String>) -> Self {
        if let UiNode::Canvas { on_drag_action_id, .. } = &mut self.0 {
            *on_drag_action_id = Some(action.into());
        }
        self
    }

    pub fn on_change(mut self, action: impl Into<String>) -> Self {
        if let UiNode::Input { on_change_action_id, .. } = &mut self.0 {
            *on_change_action_id = Some(action.into());
        }
        self
    }

    pub fn value(mut self, val: impl Into<String>) -> Self {
        if let UiNode::Input { value, .. } = &mut self.0 {
            *value = val.into();
        }
        self
    }

    pub fn variant(mut self, v: ButtonVariant) -> Self {
        if let UiNode::Button { variant, .. } = &mut self.0 {
            *variant = v;
        }
        self
    }

    pub fn multiline(mut self, lines: i32) -> Self {
        if let UiNode::Input { multiline, max_lines, .. } = &mut self.0 {
            *multiline = true;
            *max_lines = lines.max(2);
        }
        self
    }

    pub fn error(mut self, message: impl Into<String>) -> Self {
        if let UiNode::Input { is_error, error_text, .. } = &mut self.0 {
            *is_error = true;
            *error_text = Some(message.into());
        }
        self
    }

    pub fn subtitle(mut self, sub: impl Into<String>) -> Self {
        if let UiNode::ListItem { subtitle, .. } = &mut self.0 {
            *subtitle = Some(sub.into());
        }
        self
    }

    pub fn leading_icon(mut self, icon: impl Into<String>) -> Self {
        match &mut self.0 {
            UiNode::Button { leading_icon, .. } => *leading_icon = Some(icon.into()),
            UiNode::ListItem { leading_icon, .. } => *leading_icon = Some(icon.into()),
            _ => {}
        }
        self
    }

    pub fn dialog_actions(
        mut self,
        confirm_label: impl Into<String>,
        confirm_action: impl Into<String>,
        dismiss_label: Option<String>,
        dismiss_action: Option<String>,
    ) -> Self {
        if let UiNode::Dialog {
            confirm_label: cl,
            confirm_action_id: ca,
            dismiss_label: dl,
            dismiss_action_id: da,
            ..
        } = &mut self.0
        {
            *cl = Some(confirm_label.into());
            *ca = Some(confirm_action.into());
            *dl = dismiss_label;
            *da = dismiss_action;
        }
        self
    }

    fn style_mut(&mut self) -> &mut Option<NodeStyle> {
        match &mut self.0 {
            UiNode::Button { style, .. }
            | UiNode::Text { style, .. }
            | UiNode::Input { style, .. }
            | UiNode::Column { style, .. }
            | UiNode::Row { style, .. }
            | UiNode::LazyColumn { style, .. }
            | UiNode::Card { style, .. }
            | UiNode::Switch { style, .. }
            | UiNode::Slider { style, .. }
            | UiNode::Dropdown { style, .. }
            | UiNode::Icon { style, .. }
            | UiNode::IconButton { style, .. }
            | UiNode::Spacer { style, .. }
            | UiNode::Divider { style, .. }
            | UiNode::Canvas { style, .. }
            | UiNode::Box { style, .. }
            | UiNode::Grid { style, .. }
            | UiNode::Tabs { style, .. }
            | UiNode::Expandable { style, .. }
            | UiNode::Checkbox { style, .. }
            | UiNode::ChipGroup { style, .. }
            | UiNode::Progress { style, .. }
            | UiNode::ListItem { style, .. }
            | UiNode::Banner { style, .. }
            | UiNode::CodeBlock { style, .. }
            | UiNode::Badge { style, .. }
            | UiNode::Dialog { style, .. } => style,
        }
    }

    pub fn style(mut self, node_style: NodeStyle) -> Self {
        *self.style_mut() = Some(node_style);
        self
    }

    pub fn padding(mut self, dp: i32) -> Self {
        self.style_mut().get_or_insert_with(Default::default).padding_dp = Some(dp);
        self
    }

    pub fn fill_max_width(mut self) -> Self {
        self.style_mut().get_or_insert_with(Default::default).fill_max_width = true;
        self
    }

    pub fn weight(mut self, w: f32) -> Self {
        self.style_mut().get_or_insert_with(Default::default).weight = Some(w);
        self
    }

    pub fn background(mut self, color: ColorRole) -> Self {
        self.style_mut().get_or_insert_with(Default::default).background = Some(color);
        self
    }

    pub fn corner_radius(mut self, dp: i32) -> Self {
        self.style_mut().get_or_insert_with(Default::default).corner_radius_dp = Some(dp);
        self
    }

    pub fn scrollable(mut self) -> Self {
        self.style_mut().get_or_insert_with(Default::default).scrollable = true;
        self
    }

    pub fn id(mut self, new_id: impl Into<String>) -> Self {
        let new_id = new_id.into();
        match &mut self.0 {
            UiNode::Text { id, .. }
            | UiNode::Button { id, .. }
            | UiNode::Input { id, .. }
            | UiNode::Column { id, .. }
            | UiNode::Row { id, .. }
            | UiNode::LazyColumn { id, .. }
            | UiNode::Card { id, .. }
            | UiNode::IconButton { id, .. }
            | UiNode::Icon { id, .. }
            | UiNode::Spacer { id, .. }
            | UiNode::Switch { id, .. }
            | UiNode::Dropdown { id, .. }
            | UiNode::Slider { id, .. }
            | UiNode::Divider { id, .. }
            | UiNode::Canvas { id, .. }
            | UiNode::Box { id, .. }
            | UiNode::Grid { id, .. }
            | UiNode::Tabs { id, .. }
            | UiNode::Expandable { id, .. }
            | UiNode::Checkbox { id, .. }
            | UiNode::ChipGroup { id, .. }
            | UiNode::Progress { id, .. }
            | UiNode::ListItem { id, .. }
            | UiNode::Banner { id, .. }
            | UiNode::CodeBlock { id, .. }
            | UiNode::Badge { id, .. }
            | UiNode::Dialog { id, .. } => *id = new_id,
        }
        self
    }

    pub fn bold(mut self) -> Self {
        if let UiNode::Text { bold, .. } = &mut self.0 {
            *bold = true;
        }
        self
    }

    pub fn disabled(mut self) -> Self {
        match &mut self.0 {
            UiNode::Button { enabled, .. } | UiNode::Checkbox { enabled, .. } => *enabled = false,
            _ => {}
        }
        self
    }

    pub fn build(self) -> UiNode {
        self.0
    }
}

impl From<UiNode> for UiBuilder {
    fn from(node: UiNode) -> Self {
        UiBuilder(node)
    }
}

impl From<UiBuilder> for UiNode {
    fn from(builder: UiBuilder) -> Self {
        builder.0
    }
}

// ---------------------------------------------------------------------------
// Action ID prefixing
// ---------------------------------------------------------------------------

fn prefix_action(slot: &mut Option<String>, prefix: &str) {
    if let Some(aid) = slot.take() {
        *slot = Some(format!("{}{}{}", prefix, ACTION_SEPARATOR, aid));
    }
}

fn prefix_node(node: &mut UiNode, prefix: &str) {
    match node {
        UiNode::Button { action_id, .. }
        | UiNode::IconButton { action_id, .. }
        | UiNode::Switch { action_id, .. }
        | UiNode::Slider { action_id, .. }
        | UiNode::Dropdown { action_id, .. }
        | UiNode::Checkbox { action_id, .. }
        | UiNode::ChipGroup { action_id, .. }
        | UiNode::ListItem { action_id, .. } => prefix_action(action_id, prefix),
        UiNode::Card { children, action_id, .. }
        | UiNode::Expandable { children, action_id, .. } => {
            prefix_action(action_id, prefix);
            for child in children.iter_mut() {
                prefix_node(child, prefix);
            }
        }
        UiNode::Tabs { tabs, action_id, .. } => {
            prefix_action(action_id, prefix);
            for tab in tabs.iter_mut() {
                prefix_node(&mut tab.content, prefix);
            }
        }
        UiNode::Dialog {
            children,
            confirm_action_id,
            dismiss_action_id,
            ..
        } => {
            prefix_action(confirm_action_id, prefix);
            prefix_action(dismiss_action_id, prefix);
            for child in children.iter_mut() {
                prefix_node(child, prefix);
            }
        }
        UiNode::Banner { dismiss_action_id, .. } => prefix_action(dismiss_action_id, prefix),
        UiNode::Canvas {
            on_tap_action_id,
            on_drag_action_id,
            ..
        } => {
            prefix_action(on_tap_action_id, prefix);
            prefix_action(on_drag_action_id, prefix);
        }
        UiNode::Input { on_change_action_id, .. } => prefix_action(on_change_action_id, prefix),
        UiNode::Column { children, .. }
        | UiNode::Row { children, .. }
        | UiNode::LazyColumn { children, .. }
        | UiNode::Box { children, .. }
        | UiNode::Grid { children, .. } => {
            for child in children.iter_mut() {
                prefix_node(child, prefix);
            }
        }
        UiNode::Text { .. }
        | UiNode::Icon { .. }
        | UiNode::Spacer { .. }
        | UiNode::Divider { .. }
        | UiNode::Progress { .. }
        | UiNode::CodeBlock { .. }
        | UiNode::Badge { .. } => {}
    }
}

fn strip_prefix(action_id: &str) -> (&str, &str) {
    match action_id.split_once(ACTION_SEPARATOR) {
        Some((comp_id, rest)) => (comp_id, rest),
        None => ("", action_id),
    }
}

// ---------------------------------------------------------------------------
// Component registry
// ---------------------------------------------------------------------------

struct UiRegistration {
    component_id: String,
    slot: Slot,
    component: Box<dyn UiComponent>,
}

static UI_REGISTRY: LazyLock<Mutex<Vec<UiRegistration>>> = LazyLock::new(|| Mutex::new(Vec::new()));

/// Launch a UI component into the given slot.
///
/// Multiple components can be launched into the same slot.
/// Each component gets a unique ID; action IDs in the UI tree
/// are automatically prefixed for correct routing.
pub fn launch_ui(slot: &Slot, component: impl UiComponent + 'static) {
    let component_id = next_component_id();

    let mut boxed = Box::new(component);
    boxed.init();

    reset_node_counter();
    let mut ui = boxed.render();
    prefix_node(&mut ui, &component_id);

    let ui_json = serde_json::to_string(&ui).unwrap_or_default();

    UI_REGISTRY.lock().unwrap().push(UiRegistration {
        component_id: component_id.clone(),
        slot: slot.clone(),
        component: boxed,
    });

    let slot_str = slot.as_str();
    let (slot_ptr, slot_len) = ffi::str_ptr_len(slot_str);
    let (cid_ptr, cid_len) = ffi::str_ptr_len(&component_id);
    let (ui_ptr, ui_len) = ffi::str_ptr_len(&ui_json);
    unsafe {
        ffi::host_launch_ui(slot_ptr, slot_len, cid_ptr, cid_len, ui_ptr, ui_len);
    }
}

/// Update a component's UI in its slot (re-renders and sends to host).
pub fn update_ui(component_id: &str) {
    let extracted = {
        let mut guard = UI_REGISTRY.lock().unwrap();
        guard
            .iter()
            .position(|r| r.component_id == component_id)
            .map(|idx| guard.remove(idx))
    };
    if let Some(reg) = extracted {
        reset_node_counter();
        let mut ui = reg.component.render();
        prefix_node(&mut ui, component_id);
        let ui_json = serde_json::to_string(&ui).unwrap_or_default();
        let slot_str = reg.slot.as_str().to_string();

        UI_REGISTRY.lock().unwrap().push(reg);

        let (slot_ptr, slot_len) = ffi::str_ptr_len(&slot_str);
        let (cid_ptr, cid_len) = ffi::str_ptr_len(component_id);
        let (ui_ptr, ui_len) = ffi::str_ptr_len(&ui_json);
        unsafe {
            ffi::host_launch_ui(slot_ptr, slot_len, cid_ptr, cid_len, ui_ptr, ui_len);
        }
    }
}

/// Close a previously launched UI component and remove it from the registry.
pub fn close_ui(component_id: &str) {
    {
        let mut guard = UI_REGISTRY.lock().unwrap();
        if let Some(idx) = guard.iter().position(|r| r.component_id == component_id) {
            guard.remove(idx);
        }
    }
    let (cid_ptr, cid_len) = ffi::str_ptr_len(component_id);
    unsafe {
        ffi::host_close_ui(cid_ptr, cid_len);
    }
}

/// Handle an incoming UI action from the host.
///
/// Parses the prefixed action ID to find the target component,
/// forwards the plain action, and returns an updated UI JSON (or None).
pub fn handle_action(action_id: &str, payload: Option<&str>) -> Option<String> {
    let (comp_id, plain_action) = strip_prefix(action_id);

    if !comp_id.is_empty() {
        let extracted = {
            let mut guard = UI_REGISTRY.lock().unwrap();
            guard.iter().position(|r| r.component_id == comp_id).map(|idx| guard.remove(idx))
        };
        if let Some(mut reg) = extracted {
            reg.component.on_action(plain_action, payload);
            reset_node_counter();
            let mut ui = reg.component.render();
            prefix_node(&mut ui, comp_id);
            UI_REGISTRY.lock().unwrap().push(reg);
            return Some(serde_json::to_string(&ui).unwrap_or_default());
        }
    }

    // Fallback: dispatch to Plugin::on_ui_action
    crate::plugin_store::with_mut(|plugin| {
        plugin.on_ui_action(action_id, payload.map(|s| s.to_string()))
    })
    .flatten()
    .map(|ui| serde_json::to_string(&ui).unwrap_or_default())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_ui_builder_button() {
        let ui = UiBuilder::button("Click me").on_click("my_action").build();
        match ui {
            UiNode::Button { label, action_id, .. } => {
                assert_eq!(label, "Click me");
                assert_eq!(action_id, Some("my_action".to_string()));
            }
            _ => panic!("Expected button"),
        }
    }

    #[test]
    fn test_ui_builder_column() {
        let node = UiBuilder::column()
            .child(UiBuilder::text("Hello"))
            .child(UiBuilder::button("OK"))
            .build();
        match node {
            UiNode::Column { children, .. } => assert_eq!(children.len(), 2),
            _ => panic!("Expected column"),
        }
    }

    #[test]
    fn test_prefix_and_strip() {
        let mut node = UiBuilder::button("Hi").on_click("act").build();
        prefix_node(&mut node, "c42");
        if let UiNode::Button { action_id, .. } = &node {
            assert_eq!(action_id.as_deref(), Some("c42::act"));
        } else {
            panic!("expected button");
        }
        let (comp_id, plain) = strip_prefix("c42::act");
        assert_eq!(comp_id, "c42");
        assert_eq!(plain, "act");
    }

    #[test]
    fn test_slot_serialization() {
        assert_eq!(Slot::LeftSidebar.as_str(), "core:left-sidebar");
        assert_eq!(Slot::RightSidebar.as_str(), "core:right-sidebar");
        assert_eq!(Slot::Main.as_str(), "center");
        assert_eq!(Slot::ToolbarTop.as_str(), "toolbarTop");
        assert_eq!(Slot::ToolbarBottom.as_str(), "toolbarBottom");
    }

    #[test]
    fn test_new_builders_and_prefix_routing() {
        let mut tabs_node = UiBuilder::tabs(
            0,
            vec![TabItem {
                label: "Tab 1".to_string(),
                icon: Some("settings".to_string()),
                content: UiBuilder::button("Inside Tab").on_click("tab_btn").build(),
            }],
        )
        .on_click("select_tab")
        .padding(8)
        .fill_max_width()
        .build();

        prefix_node(&mut tabs_node, "c7");
        let json = serde_json::to_string(&tabs_node).unwrap();
        assert!(json.contains("\"type\":\"Tabs\""));
        assert!(json.contains("c7::select_tab"));
        assert!(json.contains("c7::tab_btn"));
        assert!(json.contains("\"padding_dp\":8"));

        let mut canvas_node = UiBuilder::canvas(
            180,
            vec![
                DrawCommand::RoundRect {
                    x: 0.0,
                    y: 0.0,
                    width: 100.0,
                    height: 50.0,
                    radius_x: 8.0,
                    radius_y: 8.0,
                    stroke_width: 0.0,
                    color_hex: None,
                    color_role: ColorRole::Primary,
                },
                DrawCommand::Path {
                    points: vec![Point2D { x: 0.0, y: 0.0 }, Point2D { x: 10.0, y: 10.0 }],
                    closed: false,
                    stroke_width: 2.0,
                    color_hex: None,
                    color_role: ColorRole::OnSurface,
                },
            ],
        )
        .on_tap("canvas_tap")
        .on_drag("canvas_drag")
        .build();
        prefix_node(&mut canvas_node, "c8");
        let canvas_json = serde_json::to_string(&canvas_node).unwrap();
        assert!(canvas_json.contains("c8::canvas_tap"));
        assert!(canvas_json.contains("c8::canvas_drag"));
    }
}
