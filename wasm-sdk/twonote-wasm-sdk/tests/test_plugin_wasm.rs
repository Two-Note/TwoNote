/// Integration test for the test_plugin Wasm binary.
///
/// Validates:
/// - All required exports are present in the binary
/// - All required host imports are present in the binary
/// - The plugin_metadata custom section contains valid JSON
/// - The metadata matches what the #[plugin] macro was configured with
///
/// Run:
///   cargo build --release --target wasm32-unknown-unknown --example test_plugin
///   cargo test --test test_plugin_wasm

use std::path::PathBuf;

use serde_json;

fn wasm_path() -> PathBuf {
    let target_dir = std::env::var_os("CARGO_TARGET_DIR")
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../target"));
    target_dir.join("wasm32-unknown-unknown/release/examples/test_plugin.wasm")
}

#[test]
fn test_plugin_binary_exists() {
    let path = wasm_path();
    assert!(
        path.exists(),
        "test_plugin.wasm not found at {}\n\
         Build: cargo build --release --target wasm32-unknown-unknown --example test_plugin",
        path.display()
    );
}

#[test]
fn test_plugin_wasm_structure() {
    let wasm_bytes = std::fs::read(wasm_path()).expect("Failed to read Wasm binary");

    // Helper: find a UTF-8 string in raw bytes
    let find_str = |s: &str| -> bool {
        let needle = s.as_bytes();
        wasm_bytes.windows(needle.len()).any(|w| w == needle)
    };

    // ---- Validate exports (names appear as strings in the binary) ----

    let required_exports = [
        "plugin_load",
        "plugin_unload",
        "plugin_suspend",
        "plugin_resume",
        "alloc",
        "dealloc",
        "invoke_capability",
        "on_capability_response",
        "on_event",
        "on_ui_action",
    ];
    for exp in &required_exports {
        assert!(
            find_str(exp),
            "Missing required export: {exp}"
        );
    }

    // ---- Validate imports ----

    let required_imports = [
        "host_register_capability",
        "host_send_request",
        "host_subscribe_event",
        "host_publish_event",
        "host_launch_ui",
        "host_log",
    ];
    for name in &required_imports {
        assert!(
            find_str(name),
            "Missing required import: {name}"
        );
    }

    // ---- Find and validate plugin_metadata custom section ----

    let meta_marker = b"plugin_metadata";
    let meta_pos = wasm_bytes.windows(meta_marker.len())
        .position(|w| w == meta_marker)
        .expect("Missing plugin_metadata custom section");

    // JSON starts after the marker
    let search_start = meta_pos + meta_marker.len();
    let brace_pos = wasm_bytes[search_start..].iter()
        .position(|&b| b == b'{')
        .expect("No JSON object found after plugin_metadata marker");
    let json_start = search_start + brace_pos;

    // Parse balanced braces to find JSON end
    let mut depth = 0u32;
    let json_end = wasm_bytes[json_start..].iter()
        .position(|&b| {
            if b == b'{' { depth += 1; }
            else if b == b'}' {
                depth -= 1;
                if depth == 0 { return true; }
            }
            false
        })
        .map(|i| json_start + i + 1)
        .expect("Unbalanced JSON in plugin_metadata");

    let json_bytes = &wasm_bytes[json_start..json_end];
    let metadata_json = std::str::from_utf8(json_bytes)
        .expect("plugin_metadata is not valid UTF-8");

    let parsed: serde_json::Value =
        serde_json::from_str(metadata_json).expect("plugin_metadata is not valid JSON");

    assert_eq!(parsed["name"], "TestPlugin", "metadata name mismatch");
    assert_eq!(parsed["namespace"], "org.twonote.test", "metadata namespace mismatch");
    assert_eq!(parsed["version"], "0.1.0", "metadata version mismatch");
    assert_eq!(
        parsed["capabilities"],
        serde_json::json!(["org.twonote.ui.open"]),
        "metadata capabilities mismatch"
    );
    assert_eq!(
        parsed["dependencies"],
        serde_json::json!(["org.twonote.ui"]),
        "metadata dependencies mismatch"
    );
}
