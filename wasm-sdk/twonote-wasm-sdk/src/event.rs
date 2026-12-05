use std::collections::HashMap;
use std::sync::{Arc, LazyLock, Mutex};

type Handler = Arc<Mutex<Box<dyn Fn(&str) + Send>>>;

static SUBSCRIPTIONS: LazyLock<Mutex<HashMap<String, Vec<Handler>>>> =
    LazyLock::new(|| Mutex::new(HashMap::new()));

/// Subscribe a handler to a specific event topic.
pub fn subscribe(topic: &str, handler: Box<dyn Fn(&str) + Send>) {
    SUBSCRIPTIONS
        .lock()
        .unwrap()
        .entry(topic.to_string())
        .or_default()
        .push(Arc::new(Mutex::new(handler)));
}

/// Dispatch an event payload to all handlers subscribed to the topic.
///
/// Releases the registry lock before invoking handlers so handlers can
/// safely subscribe to additional topics without deadlocking.
pub fn dispatch(topic: &str, payload_json: &str) {
    let handlers: Vec<Handler> = {
        let guard = SUBSCRIPTIONS.lock().unwrap();
        guard.get(topic).cloned().unwrap_or_default()
    };
    for handler in handlers {
        let guard = handler.lock().unwrap();
        guard(payload_json);
    }
}
