use std::collections::HashMap;
use std::sync::{Arc, LazyLock, Mutex};

type Handler = Arc<Mutex<Box<dyn Fn(&str) -> String + Send>>>;

static HANDLERS: LazyLock<Mutex<HashMap<String, (String, Handler)>>> =
    LazyLock::new(|| Mutex::new(HashMap::new()));

/// Register a capability handler under the given name and visibility.
pub fn register(name: &str, visibility: &str, handler: Box<dyn Fn(&str) -> String + Send>) {
    HANDLERS
        .lock()
        .unwrap()
        .insert(name.to_string(), (visibility.to_string(), Arc::new(Mutex::new(handler))));
}

/// Dispatch an incoming capability call to the registered handler.
///
/// Releases the registry lock before invoking the handler so handlers can
/// safely register additional capabilities without deadlocking.
pub fn dispatch(name: &str, input_json: &str) -> Option<String> {
    let handler = {
        let guard = HANDLERS.lock().unwrap();
        guard.get(name).map(|(_, h)| Arc::clone(h))
    };
    handler.map(|h| {
        let guard = h.lock().unwrap();
        guard(input_json)
    })
}
