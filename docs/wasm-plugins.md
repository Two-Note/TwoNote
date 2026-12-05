# Developing TwoNote WebAssembly Plugins

TwoNote supports dynamic, sandboxed plugins compiled to WebAssembly (`wasm32-unknown-unknown`) using the Rust `twonote-wasm-sdk` crate. Wasm plugins run across Desktop (JVM via Chicory), Android, Web JS, and Web Wasm.

---

## 1. Architecture & Security Model

Each Wasm plugin binary (`.wasm`) is a self-contained module with custom sections embedded at compile/sign time:

- **`plugin_metadata`** (required): JSON describing `name`, `namespace`, `version`, `capabilities`, `publishedEvents`, `subscribedEvents`, `dependencies`, and `contracts`.
- **`plugin_i18n`** (optional): JSON mapping BCP-47 locale codes (`"en"`, `"de"`, ...) to translation key-value maps.
- **`plugin_signature`** (required in production): Ed25519 signature over the entire `.wasm` binary excluding `plugin_signature`.

### Trust & Sandboxing
- **Ed25519 + TOFU**: `PluginTrustManager` verifies the Ed25519 signature on load and pins the signer's public key per namespace (Trust-on-First-Use). First-time loads require explicit user approval in the Plugin Store.
- **Namespace Isolation**: Dynamic plugins cannot claim built-in or reserved core namespaces (`org.twonote.system`, `org.twonote.io`, `org.twonote.ui`, `org.twonote.settings`, `org.twonote.plugin-loader`, `org.twonote.plugin-store`), and `namespace` must match `^[a-zA-Z0-9][a-zA-Z0-9._-]{1,127}$`.
- **Resource Limits**:
  - **Linear Memory**: Capped at 512 Wasm pages (32 MiB).
  - **Instruction Budget**: 50,000,000 instructions per exported call on JVM/Android (Chicory).

---

## 2. Quick Start

### `Cargo.toml`
Create a Rust library crate targeting `cdylib`:

```toml
[package]
name = "my-twonote-plugin"
version = "0.1.0"
edition = "2021"

[lib]
crate-type = ["cdylib"]

[dependencies]
twonote-wasm-sdk = { path = "../wasm-sdk/twonote-wasm-sdk" }
serde = { version = "1", features = ["derive"] }
serde_json = "1"
```

### Minimal Plugin (`src/lib.rs`)

```rust
use twonote_wasm_sdk::prelude::*;

#[plugin(
    name = "Hello World",
    namespace = "com.example.hello",
    version = "0.1.0",
    capabilities = ["org.twonote.ui.open"],
    dependencies = ["org.twonote.ui@^1.0.0"]
)]
#[derive(Default)]
struct HelloPlugin;

impl Plugin for HelloPlugin {
    fn init(&mut self, ctx: &Context) {
        ctx.log(LogLevel::Info, "Hello Wasm plugin initialized");
        ctx.launch_ui(Slot::Main, HelloView);
    }
}

struct HelloView;

impl UiComponent for HelloView {
    fn render(&self) -> UiNode {
        UiBuilder::column()
            .child(UiBuilder::text("Hello from WebAssembly!").bold())
            .build()
    }

    fn on_action(&mut self, _action_id: &str, _payload: Option<&str>) {}
}
```

---

## 3. Capabilities & Cross-Plugin RPC

Plugins expose capabilities to other plugins and invoke host/other-plugin capabilities asynchronously using JSON payloads:

```rust
// Register a capability
ctx.register_capability::<String, String>("greet", Visibility::Public, |name| {
    format!("Hello, {name}!")
});

// Call another plugin's capability (must be declared in `capabilities = [...]` if PROTECTED)
ctx.send_request::<(), String>("org.twonote.system", "get_locale", (), |locale| {
    let ctx = Context;
    ctx.log(LogLevel::Info, format!("Current locale: {locale}"));
});
```

---

## 4. Events (Pub/Sub)

Declare `published_events` and `subscribed_events` in `#[plugin(...)]` for any topics outside your own namespace:

```rust
#[plugin(
    name = "Watcher",
    namespace = "com.example.watcher",
    version = "0.1.0",
    subscribed_events = ["org.twonote.system.locale_changed"]
)]
```

```rust
ctx.subscribe_event::<String>("org.twonote.system.locale_changed", |new_locale| {
    let ctx = Context;
    ctx.log(LogLevel::Info, format!("Locale changed to {new_locale}"));
});
```

---

## 5. Declarative UI

`UiComponent` renders a JSON `UIDescriptor` tree rendered natively in Compose Multiplatform (`WasmUIRenderer`):

- **Slots**: `Slot::LeftSidebar`, `Slot::RightSidebar`, `Slot::Main`, `Slot::Dialog(...)`, `Slot::Floating`, `Slot::ToolbarTop`, `Slot::ToolbarBottom`, `Slot::CompactTopBarLeft`, `Slot::CompactTopBarRight`, `Slot::Root`. Call `ctx.close_ui(component_id)` to dismiss a launched component.
- **Layout & Navigation**: `UiBuilder::column()`, `row()`, `lazy_column()`, `r#box()`, `grid(columns)`, `card()`, `tabs(selected_index, tabs)`, `expandable(title, expanded)`.
- **Controls & Inputs**: `UiBuilder::button(...)` (with `.variant(ButtonVariant::Filled | Outlined | Text | Tonal | Danger)` and `.leading_icon(...)`), `input(...)` (with `.multiline(lines)`, `.error(msg)`), `checkbox(checked, label)`, `switch(...)`, `slider(...)`, `dropdown(...)`, `chip_group(chips, multi_select)`, `icon_button(...)`.
- **Content & Feedback**: `UiBuilder::text(...)`, `list_item(title)`, `banner(message, severity)`, `progress_linear(value)` / `progress_circular(value)`, `code_block(code, language)`, `badge(text)`, `dialog(title, open)`, `icon(...)`, `spacer(...)`, `divider()`.
- **Interactive Canvas**: `UiBuilder::canvas(height_dp, commands)` supports `DrawCommand::Line`, `Rect`, `Circle`, `RoundRect`, `Arc`, `Path`, and `Text`, plus `.on_tap(action)` and `.on_drag(action)` (delivering `"x,y"` payloads).
- **Styling**: Use `.padding(dp)`, `.fill_max_width()`, `.weight(f)`, `.background(ColorRole)`, `.corner_radius(dp)`, `.scrollable()`, or `.style(NodeStyle { ... })`. Semantic `ColorRole` (`Primary`, `OnPrimary`, `PrimaryContainer`, `OnPrimaryContainer`, `Secondary`, `SecondaryContainer`, `Surface`, `SurfaceVariant`, `OnSurface`, `OnSurfaceVariant`, `Outline`, `Error`) and `IconSizeRole` (`Tiny`, `Xs`, `Small`, `Medium`, `LargeDesktop`, `LargeMobile`) adapt automatically to light/dark themes.

---

## 6. Translations (i18n)

TwoNote resolves Wasm UI translations **on the host** from the `plugin_i18n` custom section, so switching the app language updates all visible Wasm UIs immediately without re-entering Wasm.

1. Create `i18n/en.json` and `i18n/de.json` (relative to your crate's `Cargo.toml`):

```json
// i18n/en.json
{
  "__locale__": "English",
  "plugin.name": "Counter",
  "title": "Wasm Counter Plugin",
  "count_label": "Count: {0}",
  "reset": "Reset"
}
```

2. Point `i18n_dir` in `#[plugin(...)]` to that directory:

```rust
#[plugin(
    name = "Counter",
    namespace = "org.twonote.counter",
    version = "0.2.0",
    capabilities = ["org.twonote.ui.open"],
    i18n_dir = "i18n"
)]
```

3. Use `tr("key")` and `tr_args("key", &[...])` in your `UiComponent::render`:

```rust
UiBuilder::text(tr("title")).bold()
UiBuilder::text(tr_args("count_label", &[&self.count.to_string()]))
UiBuilder::button(tr("reset")).on_click("reset")
```

- The `"plugin.name"` key (if present) is also used as the localized tab/panel title.
- Missing keys fall back to `"en"`, then to the key itself.
- If your Rust logic itself needs the active locale (e.g., for locale-specific date formatting), call `ctx.get_locale(|locale| ...)` and subscribe to `"org.twonote.system.locale_changed"`.

See [counter.rs](../wasm-sdk/twonote-wasm-sdk/examples/counter.rs) for a complete working example.

---

## 7. Contracts

To provide a swappable implementation of a TwoNote core contract (such as `org.twonote.contract.editor_layer`, `org.twonote.contract.file_tree`, `org.twonote.contract.calendar`, `org.twonote.contract.sync`, or `org.twonote.contract.settings_ui`), declare it in `#[plugin(...)]`:

```rust
#[plugin(
    name = "My Editor Layer",
    namespace = "com.example.editor",
    version = "1.0.0",
    contracts = ["org.twonote.contract.editor_layer"]
)]
```

Users can switch between built-in and Wasm contract providers in the **Plugin Store -> Installed & Contracts** tab.

---

## 8. Building, Signing, Installing & Testing

Inside `devenv shell`:

```bash
# Build a release Wasm binary
cargo build --manifest-path my-plugin/Cargo.toml --target wasm32-unknown-unknown --release

# Sign with the persistent dev Ed25519 key
wasm-sign target/wasm32-unknown-unknown/release/my_twonote_plugin.wasm

# Sign and install directly into the local global/plugins/ directory
wasm-install target/wasm32-unknown-unknown/release/my_twonote_plugin.wasm

# Run the wasm-sdk test suite (builds examples & verifies custom sections)
test-wasm-sdk
```
