use std::collections::HashMap;
use std::sync::atomic::{AtomicI32, Ordering};
use std::sync::{LazyLock, Mutex};

type Callback = Box<dyn FnOnce(String) + Send>;

static CALLBACKS: LazyLock<Mutex<HashMap<i32, Callback>>> =
    LazyLock::new(|| Mutex::new(HashMap::new()));
static NEXT_ID: AtomicI32 = AtomicI32::new(1);

/// Store a callback and return its unique request ID.
///
/// The ID is used to correlate an incoming response with the
/// original `send_request` call.
pub fn store(callback: Callback) -> i32 {
    let id = NEXT_ID.fetch_add(1, Ordering::SeqCst);
    CALLBACKS.lock().unwrap().insert(id, callback);
    id
}

/// Deliver a capability response to the stored callback and remove it.
pub fn dispatch(request_id: i32, result_json: String) {
    if let Some(cb) = CALLBACKS.lock().unwrap().remove(&request_id) {
        cb(result_json);
    }
}

/// Remove a stored callback without invoking it (e.g. if `host_send_request` failed).
pub fn remove(request_id: i32) {
    CALLBACKS.lock().unwrap().remove(&request_id);
}
