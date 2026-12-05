use serde::de::DeserializeOwned;
use serde::Serialize;

use crate::callback;
use crate::capability;
use crate::event;
use crate::ffi;
use crate::ui::{self, Slot, UiComponent};

/// Visibility level for a registered capability.
pub enum Visibility {
    Public,
    Protected,
    Private,
}

impl Visibility {
    fn as_str(&self) -> &str {
        match self {
            Visibility::Public => "public",
            Visibility::Protected => "protected",
            Visibility::Private => "private",
        }
    }
}

/// Log level for diagnostic messages.
pub enum LogLevel {
    Debug,
    Info,
    Warn,
    Error,
}

impl LogLevel {
    fn as_str(&self) -> &str {
        match self {
            LogLevel::Debug => "debug",
            LogLevel::Info => "info",
            LogLevel::Warn => "warn",
            LogLevel::Error => "error",
        }
    }
}

/// Plugin context passed to `Plugin::init()`.
///
/// Provides all host interaction methods: capability registration,
/// cross-plugin requests, event pub/sub, UI launching, and logging.
pub struct Context;

impl Context {
    /// Register a capability that this plugin provides.
    ///
    /// `I` is the input type (deserialized from JSON) and `O` is the output type
    /// (serialized to JSON). The handler is a closure or function pointer.
    pub fn register_capability<I, O>(
        &self,
        name: &str,
        visibility: Visibility,
        handler: impl Fn(I) -> O + Send + 'static,
    ) where
        I: DeserializeOwned + 'static,
        O: Serialize + 'static,
    {
        let cap_name = name.to_string();
        let wrapped: Box<dyn Fn(&str) -> String + Send> = Box::new(move |input_json| {
            let input: I = match serde_json::from_str(input_json) {
                Ok(v) => v,
                Err(e) => {
                    Context.log(
                        LogLevel::Error,
                        &format!("Failed to deserialize input for capability '{cap_name}': {e}"),
                    );
                    return String::new();
                }
            };
            let output: O = handler(input);
            match serde_json::to_string(&output) {
                Ok(s) => s,
                Err(e) => {
                    Context.log(
                        LogLevel::Error,
                        &format!("Failed to serialize output for capability '{cap_name}': {e}"),
                    );
                    String::new()
                }
            }
        });
        capability::register(name, visibility.as_str(), wrapped);

        let (name_ptr, name_len) = ffi::str_ptr_len(name);
        let (vis_ptr, vis_len) = ffi::str_ptr_len(visibility.as_str());
        unsafe {
            ffi::host_register_capability(name_ptr, name_len, vis_ptr, vis_len);
        }
    }

    /// Send a cross-plugin capability request. The result is delivered asynchronously
    /// via the `callback` closure.
    pub fn send_request<I, O>(
        &self,
        namespace: &str,
        capability: &str,
        input: I,
        callback: impl FnOnce(O) + Send + 'static,
    ) where
        I: Serialize + 'static,
        O: DeserializeOwned + 'static,
    {
        let input_json = match serde_json::to_string(&input) {
            Ok(s) => s,
            Err(e) => {
                self.log(
                    LogLevel::Error,
                    &format!("Failed to serialize send_request input for '{namespace}.{capability}': {e}"),
                );
                return;
            }
        };
        let target_desc = format!("{namespace}.{capability}");
        let wrapped: Box<dyn FnOnce(String) + Send> = Box::new(move |result_json| {
            if result_json.is_empty() {
                Context.log(
                    LogLevel::Warn,
                    &format!("Capability request '{target_desc}' failed or returned empty response"),
                );
                return;
            }
            match serde_json::from_str::<O>(&result_json) {
                Ok(result) => callback(result),
                Err(e) => {
                    Context.log(
                        LogLevel::Error,
                        &format!("Failed to deserialize response from '{target_desc}': {e}"),
                    );
                }
            }
        });

        let request_id = callback::store(wrapped);

        let (ns_ptr, ns_len) = ffi::str_ptr_len(namespace);
        let (cap_ptr, cap_len) = ffi::str_ptr_len(capability);
        let (in_ptr, in_len) = ffi::str_ptr_len(&input_json);
        let status = unsafe {
            ffi::host_send_request(ns_ptr, ns_len, cap_ptr, cap_len, in_ptr, in_len, request_id)
        };
        if status != 0 {
            callback::remove(request_id);
        }
    }

    /// Query the current host locale tag (e.g. `"en"`, `"de"`).
    pub fn get_locale(&self, callback: impl FnOnce(String) + Send + 'static) {
        self.send_request("org.twonote.system", "get_locale", (), callback);
    }

    /// Subscribe to a kernel event topic.
    pub fn subscribe_event<T>(&self, topic: &str, callback: impl Fn(T) + Send + 'static)
    where
        T: DeserializeOwned + 'static,
    {
        let topic_name = topic.to_string();
        let wrapped: Box<dyn Fn(&str) + Send> = Box::new(move |payload_json| {
            match serde_json::from_str::<T>(payload_json) {
                Ok(payload) => callback(payload),
                Err(e) => {
                    Context.log(
                        LogLevel::Error,
                        &format!("Failed to deserialize event payload for '{topic_name}': {e}"),
                    );
                }
            }
        });
        event::subscribe(topic, wrapped);

        let (ptr, len) = ffi::str_ptr_len(topic);
        unsafe {
            ffi::host_subscribe_event(ptr, len);
        }
    }

    /// Publish an event to the kernel.
    pub fn publish_event<T>(&self, topic: &str, payload: &T)
    where
        T: Serialize + ?Sized,
    {
        let payload_json = match serde_json::to_string(payload) {
            Ok(s) => s,
            Err(e) => {
                self.log(
                    LogLevel::Error,
                    &format!("Failed to serialize event payload for '{topic}': {e}"),
                );
                return;
            }
        };
        let (topic_ptr, topic_len) = ffi::str_ptr_len(topic);
        let (payload_ptr, payload_len) = ffi::str_ptr_len(&payload_json);
        unsafe {
            ffi::host_publish_event(topic_ptr, topic_len, payload_ptr, payload_len);
        }
    }

    /// Log a diagnostic message through the host.
    pub fn log(&self, level: LogLevel, message: &str) {
        let (level_ptr, level_len) = ffi::str_ptr_len(level.as_str());
        let (msg_ptr, msg_len) = ffi::str_ptr_len(message);
        unsafe {
            ffi::host_log(level_ptr, level_len, msg_ptr, msg_len);
        }
    }

    /// Launch a UI component into the given slot.
    ///
    /// Multiple components can be launched into the same slot.
    /// Each gets a unique ID and actions are routed correctly.
    pub fn launch_ui(&self, slot: Slot, component: impl UiComponent + 'static) {
        ui::launch_ui(&slot, component);
    }

    /// Close a previously launched UI component by its component ID.
    pub fn close_ui(&self, component_id: &str) {
        ui::close_ui(component_id);
    }

    /// Register this plugin as an implementation of a named contract (e.g. `org.twonote.contract.editor_layer`).
    pub fn register_contract(&self, contract_id: &str, priority: i32) {
        let (ptr, len) = ffi::str_ptr_len(contract_id);
        unsafe {
            ffi::host_register_contract(ptr, len, priority);
        }
    }

    /// Resolve active provider namespaces for a named contract.
    pub fn resolve_contract(
        &self,
        contract_id: &str,
        callback: impl FnOnce(Vec<String>) + Send + 'static,
    ) {
        let wrapped: Box<dyn FnOnce(String) + Send> = Box::new(move |result_json| {
            let providers: Vec<String> = serde_json::from_str(&result_json).unwrap_or_default();
            callback(providers);
        });
        let request_id = callback::store(wrapped);
        let (ptr, len) = ffi::str_ptr_len(contract_id);
        let status = unsafe {
            ffi::host_resolve_contract(ptr, len, request_id)
        };
        if status != 0 {
            callback::remove(request_id);
        }
    }
}
