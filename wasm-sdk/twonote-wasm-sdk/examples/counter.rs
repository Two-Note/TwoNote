#![cfg_attr(target_arch = "wasm32", no_main)]

use twonote_wasm_sdk::prelude::*;

#[plugin(
    name = "Counter",
    namespace = "org.twonote.counter",
    version = "0.2.0",
    capabilities = ["org.twonote.ui.open"],
    dependencies = ["org.twonote.ui@^1.0.0"],
    i18n_dir = "examples/i18n"
)]
#[derive(Default)]
struct CounterPlugin;

impl Plugin for CounterPlugin {
    fn init(&mut self, ctx: &Context) {
        ctx.log(LogLevel::Info, "Counter Wasm plugin initialized");
        ctx.launch_ui(Slot::ToolbarBottom, CounterToolbarButton);
    }
}

struct CounterToolbarButton;

impl UiComponent for CounterToolbarButton {
    fn render(&self) -> UiNode {
        UiNode::IconButton {
            id: "counter_toolbar_btn".to_string(),
            name: "pen".to_string(),
            size: IconSizeRole::LargeDesktop,
            color_role: ColorRole::OnSurface,
            content_description: tr("open_counter"),
            action_id: Some("open_counter".to_string()),
            style: None,
        }
    }

    fn on_action(&mut self, action_id: &str, _payload: Option<&str>) {
        if action_id == "open_counter" {
            let ctx = Context;
            ctx.launch_ui(Slot::Main, CounterApp { count: 0 });
        }
    }
}

struct CounterApp {
    count: i32,
}

impl UiComponent for CounterApp {
    fn render(&self) -> UiNode {
        UiBuilder::column()
            .child(
                UiBuilder::card()
                    .child(UiBuilder::text(tr("title")).bold())
                    .child(UiBuilder::text(tr_args("count_label", &[&self.count.to_string()])))
                    .child(
                        UiBuilder::row()
                            .child(UiBuilder::button("\u{2212}").on_click("decrement"))
                            .child(UiBuilder::button("+").on_click("increment"))
                            .child(UiBuilder::button(tr("reset")).on_click("reset")),
                    ),
            )
            .build()
    }

    fn on_action(&mut self, action_id: &str, _payload: Option<&str>) {
        match action_id {
            "increment" => self.count += 1,
            "decrement" => self.count -= 1,
            "reset" => self.count = 0,
            _ => {}
        }
    }
}

#[cfg(not(target_arch = "wasm32"))]
fn main() {
    println!("This example targets wasm32-unknown-unknown.");
    println!("Build: cargo build --release --target wasm32-unknown-unknown --example counter");
}
