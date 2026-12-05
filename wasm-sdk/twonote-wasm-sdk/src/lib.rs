pub mod ffi;
mod capability;
mod callback;
mod event;
#[doc(hidden)]
pub mod plugin_store;
mod ui;
pub mod context;
pub mod prelude;

pub use ui::{
    AlignmentRole, BannerSeverity, ButtonVariant, ChipItem, ColorRole, DrawCommand, IconSizeRole,
    KeyboardTypeRole, NodeStyle, Point2D, ProgressVariant, Slot, TabItem, TextRole, UiBuilder,
    UiComponent, UiNode,
};
pub use context::{Context, LogLevel, Visibility};

/// Encode a host-resolved translation key (`@i18n:<key>`) for use in `UiNode` labels/text.
pub fn tr(key: &str) -> String {
    format!("@i18n:{key}")
}

/// Encode a host-resolved translation key with positional arguments (`{0}`, `{1}`, ...).
pub fn tr_args(key: &str, args: &[&str]) -> String {
    if args.is_empty() {
        return tr(key);
    }
    let mut out = format!("@i18n:{key}");
    for arg in args {
        out.push('\u{001F}');
        out.push_str(arg);
    }
    out
}

/// Plugin trait that all TwoNote plugins must implement.
///
/// The struct must also implement `Default`.
pub trait Plugin: Send {
    /// Called once when the plugin is loaded. Set up capabilities,
    /// event subscriptions, and launch UI here.
    fn init(&mut self, ctx: &Context);

    /// Called when the editor suspends the plugin.
    fn suspend(&mut self) {}

    /// Called when the editor resumes the plugin.
    fn resume(&mut self) {}

    /// Build the initial UI tree. Override for simple single-component UIs.
    fn build_ui(&self) -> Option<UiNode> { None }

    /// Handle a UI action. Override for simple single-component UIs
    /// when not using the `UiComponent` trait.
    fn on_ui_action(&mut self, _action_id: &str, _payload: Option<String>) -> Option<UiNode> { None }
}

// ---------------------------------------------------------------------------
// Shared exported FFI functions
// ---------------------------------------------------------------------------

/// Allocate memory in the Wasm linear memory (called by the host).
#[no_mangle]
pub extern "C" fn alloc(size: usize) -> *mut u8 {
    let layout = std::alloc::Layout::from_size_align(size, 1).unwrap();
    unsafe { std::alloc::alloc(layout) }
}

/// Deallocate memory previously allocated by `alloc` (called by the host).
#[no_mangle]
pub extern "C" fn dealloc(ptr: *mut u8, size: usize) {
    let layout = std::alloc::Layout::from_size_align(size, 1).unwrap();
    unsafe { std::alloc::dealloc(ptr, layout) }
}

/// Invoke a capability handler registered by the plugin.
/// Returns a pointer to a null-terminated JSON string in Wasm memory,
/// or 0 if the capability returned no result.
#[no_mangle]
pub extern "C" fn invoke_capability(
    name_ptr: usize, name_len: usize,
    input_ptr: usize, input_len: usize,
) -> usize {
    let name = unsafe { ffi::read_string(name_ptr, name_len) };
    let input = unsafe { ffi::read_string(input_ptr, input_len) };
    let output = capability::dispatch(&name, &input)
        .unwrap_or_default();
    if output.is_empty() {
        return 0;
    }
    let (ptr, _len) = ffi::write_string_null_terminated(&output);
    ptr
}

/// Handle an event the plugin subscribed to.
#[no_mangle]
pub extern "C" fn on_event(
    topic_ptr: usize, topic_len: usize,
    payload_ptr: usize, payload_len: usize,
) -> i32 {
    let topic = unsafe { ffi::read_string(topic_ptr, topic_len) };
    let payload = unsafe { ffi::read_string(payload_ptr, payload_len) };
    event::dispatch(&topic, &payload);
    0
}

/// Handle a UI action from a rendered component.
///
/// The action_id encodes the component instance and the plain action
/// separated by `::`, allowing routing to the correct component.
#[no_mangle]
pub extern "C" fn on_ui_action(
    action_id_ptr: usize, action_id_len: usize,
    payload_ptr: usize, payload_len: usize,
) -> usize {
    let action_id = unsafe { ffi::read_string(action_id_ptr, action_id_len) };
    let payload_str = unsafe { ffi::read_string(payload_ptr, payload_len) };
    let payload_opt = if payload_str.is_empty() { None } else { Some(payload_str.as_str()) };

    let result_json = ui::handle_action(&action_id, payload_opt);
    match result_json {
        Some(json) => {
            let (ptr, _len) = ffi::write_string_null_terminated(&json);
            ptr
        }
        None => 0,
    }
}

/// Handle a response to a previous `send_request`.
#[no_mangle]
pub extern "C" fn on_capability_response(
    request_id: i32,
    result_ptr: usize, result_len: usize,
) {
    let result_json = unsafe { ffi::read_string(result_ptr, result_len) };
    callback::dispatch(request_id, result_json);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_alloc_dealloc_roundtrip() {
        let ptr = alloc(16);
        assert!(!ptr.is_null());
        dealloc(ptr, 16);
    }

    struct TestPlugin;
    impl Plugin for TestPlugin {
        fn init(&mut self, _ctx: &Context) {}
    }

    #[test]
    fn test_plugin_trait_object() {
        let mut p: Box<dyn Plugin> = Box::new(TestPlugin);
        assert_eq!(p.suspend(), ());
    }

    #[test]
    fn test_str_ptr_len_empty_is_zero() {
        assert_eq!(ffi::str_ptr_len(""), (0, 0));
        let s = "hello";
        let (ptr, len) = ffi::str_ptr_len(s);
        assert_ne!(ptr, 0);
        assert_eq!(len, 5);
    }

    #[test]
    fn test_capability_dispatch_allows_reentrant_register() {
        capability::register("reentrant_outer", "public", Box::new(|_| {
            capability::register("reentrant_inner", "public", Box::new(|_| "ok".to_string()));
            "done".to_string()
        }));
        let res = capability::dispatch("reentrant_outer", "{}");
        assert_eq!(res.as_deref(), Some("done"));
        assert_eq!(capability::dispatch("reentrant_inner", "{}").as_deref(), Some("ok"));
    }

    #[test]
    fn test_event_dispatch_allows_reentrant_subscribe() {
        event::subscribe("reentrant_topic", Box::new(|_| {
            event::subscribe("reentrant_topic_2", Box::new(|_| {}));
        }));
        event::dispatch("reentrant_topic", "\"hi\"");
    }
}
