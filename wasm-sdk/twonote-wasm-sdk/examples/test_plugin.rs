#![cfg_attr(target_arch = "wasm32", no_main)]

use serde::{Deserialize, Serialize};
use twonote_wasm_sdk::prelude::*;

// ---------------------------------------------------------------------------
// Custom types for typed capability handlers
// ---------------------------------------------------------------------------

#[derive(Serialize, Deserialize)]
struct AddInput {
    a: i32,
    b: i32,
}

#[derive(Serialize, Deserialize)]
struct GreetOutput {
    greeting: String,
}

// ---------------------------------------------------------------------------
// Plugin definition
// ---------------------------------------------------------------------------

/// Test plugin that exercises every host ↔ Wasm API surface.
///
/// Used by integration tests to verify the full SDK works end-to-end.
#[plugin(
    name = "TestPlugin",
    namespace = "org.twonote.test",
    version = "0.1.0",
    capabilities = ["org.twonote.ui.open"],
    dependencies = ["org.twonote.ui"]
)]
#[derive(Default)]
#[allow(dead_code)]
struct TestPlugin {
    echo_count: i32,
    event_count: i32,
    last_capability_result: String,
}

impl Plugin for TestPlugin {
    fn init(&mut self, ctx: &Context) {
        // ---- 1. Register capabilities ----

        ctx.register_capability::<String, String>("echo", Visibility::Public, |input| {
            format!("echo: {}", input)
        });

        ctx.register_capability::<AddInput, i32>("add", Visibility::Private, |input| {
            input.a + input.b
        });

        ctx.register_capability::<String, GreetOutput>("greet", Visibility::Public, |name| {
            GreetOutput {
                greeting: format!("Hello, {}!", name),
            }
        });

        // ---- 2. Subscribe to events ----

        ctx.subscribe_event::<String>("test:event", |payload| {
            // Received event — ideally increments a counter
            let _ = payload;
        });

        ctx.subscribe_event::<serde_json::Value>("workspace:initialized", |_payload| {
            // Workspace is ready
        });

        // ---- 3. Launch multiple UI components in different slots ----

        ctx.launch_ui(Slot::LeftSidebar, CounterPanel {
            count: 0,
        });

        ctx.launch_ui(Slot::LeftSidebar, InputPanel {
            message: String::new(),
        });

        ctx.launch_ui(Slot::RightSidebar, StatusPanel {
            status: "Ready".to_string(),
        });

        // ---- 4. Log messages at all levels ----

        ctx.log(LogLevel::Debug, "TestPlugin init: debug");
        ctx.log(LogLevel::Info, "TestPlugin initialized successfully");
        ctx.log(LogLevel::Warn, "TestPlugin: this is a warning");
        ctx.log(LogLevel::Error, "TestPlugin: this is an error (demonstration)");

        // ---- 5. Publish an event ----

        ctx.publish_event("test:event", &"plugin_loaded".to_string());

        // ---- 6. Send a cross-plugin request to self (echo) ----
        //
        // This tests the callback-ased send_request API.
        // In a real scenario, another plugin would handle 'echo'.
        // We call it on our own namespace to exercise the full path.

        ctx.send_request::<String, String>(
            "org.twonote.test",
            "echo",
            "self-test".to_string(),
            |result| {
                let _result = result;
            },
        );

        // ---- 7. Send a request with a typed struct input/output ----

        ctx.send_request::<AddInput, i32>(
            "org.twonote.test",
            "add",
            AddInput { a: 10, b: 20 },
            |sum| {
                let _sum = sum;
            },
        );
    }
}

// ---------------------------------------------------------------------------
// UI Component: counter panel (left sidebar #1)
// ---------------------------------------------------------------------------

struct CounterPanel {
    count: i32,
}

impl UiComponent for CounterPanel {
    fn render(&self) -> UiNode {
        UiBuilder::column()
            .child(UiBuilder::text("Counter Panel").bold())
            .child(UiBuilder::text(format!("Value: {}", self.count)))
            .child(
                UiBuilder::row()
                    .child(UiBuilder::button("+").on_click("increment"))
                    .child(UiBuilder::button("-").on_click("decrement")),
            )
            .build()
    }

    fn on_action(&mut self, action_id: &str, _payload: Option<&str>) {
        match action_id {
            "increment" => self.count += 1,
            "decrement" => self.count -= 1,
            _ => {}
        }
    }
}

// ---------------------------------------------------------------------------
// UI Component: input panel (left sidebar #2)
// ---------------------------------------------------------------------------

struct InputPanel {
    message: String,
}

impl UiComponent for InputPanel {
    fn render(&self) -> UiNode {
        UiBuilder::column()
            .child(UiBuilder::text("Input Panel").bold())
            .child(UiBuilder::text(format!("Message: {}", self.message)))
            .child(UiBuilder::input("Type here...").on_change("update_message"))
            .build()
    }

    fn on_action(&mut self, action_id: &str, payload: Option<&str>) {
        match action_id {
            "update_message" => {
                self.message = payload.unwrap_or("").to_string();
            }
            _ => {}
        }
    }
}

// ---------------------------------------------------------------------------
// UI Component: status panel (right sidebar)
// ---------------------------------------------------------------------------

struct StatusPanel {
    status: String,
}

impl UiComponent for StatusPanel {
    fn render(&self) -> UiNode {
        UiBuilder::column()
            .child(UiBuilder::text("Status Panel").bold())
            .child(UiBuilder::text(format!("Status: {}", self.status)))
            .child(
                UiBuilder::button("Reset").on_click("reset_status"),
            )
            .build()
    }

    fn on_action(&mut self, action_id: &str, _payload: Option<&str>) {
        match action_id {
            "reset_status" => self.status = "Reset".to_string(),
            _ => {}
        }
    }
}

// ---------------------------------------------------------------------------
// Non-Wasm stub
// ---------------------------------------------------------------------------

#[cfg(not(target_arch = "wasm32"))]
fn main() {
    println!("Test plugin — build for wasm32 target");
}
