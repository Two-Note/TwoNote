// Host: register a capability handler with the kernel.
#[link(wasm_import_module = "host")]
extern "C" {
    pub fn host_register_capability(
        name_ptr: usize, name_len: usize,
        visibility_ptr: usize, visibility_len: usize,
    ) -> i32;
}

// Host: send a cross-plugin request (callback-based, returns immediately).
#[link(wasm_import_module = "host")]
extern "C" {
    pub fn host_send_request(
        namespace_ptr: usize, namespace_len: usize,
        capability_ptr: usize, capability_len: usize,
        input_ptr: usize, input_len: usize,
        request_id: i32,
    ) -> i32;
}

// Host: subscribe to kernel events by topic.
#[link(wasm_import_module = "host")]
extern "C" {
    pub fn host_subscribe_event(topic_ptr: usize, topic_len: usize) -> i32;
}

// Host: publish an event to the kernel's event bus.
#[link(wasm_import_module = "host")]
extern "C" {
    pub fn host_publish_event(
        topic_ptr: usize, topic_len: usize,
        payload_ptr: usize, payload_len: usize,
    ) -> i32;
}

// Host: launch or update a UI component in a slot.
// The component_id allows the host to manage multiple components per slot.
// When called for an existing component_id, the host updates it in-place.
#[link(wasm_import_module = "host")]
extern "C" {
    pub fn host_launch_ui(
        slot_ptr: usize, slot_len: usize,
        component_id_ptr: usize, component_id_len: usize,
        ui_json_ptr: usize, ui_json_len: usize,
    ) -> i32;
}

// Host: close a previously launched UI component by component_id.
#[link(wasm_import_module = "host")]
extern "C" {
    pub fn host_close_ui(
        component_id_ptr: usize, component_id_len: usize,
    ) -> i32;
}

// Host: log a diagnostic message through the host.
#[link(wasm_import_module = "host")]
extern "C" {
    pub fn host_log(
        level_ptr: usize, level_len: usize,
        msg_ptr: usize, msg_len: usize,
    ) -> i32;
}

// Host: register this plugin as an implementation of a named contract.
#[link(wasm_import_module = "host")]
extern "C" {
    pub fn host_register_contract(
        contract_ptr: usize, contract_len: usize,
        priority: i32,
    ) -> i32;
}

// Host: resolve providers implementing a named contract (callback-based).
#[link(wasm_import_module = "host")]
extern "C" {
    pub fn host_resolve_contract(
        contract_ptr: usize, contract_len: usize,
        request_id: i32,
    ) -> i32;
}

/// Return `(ptr, len)` for an existing `&str` slice without allocating.
/// Returns `(0, 0)` for empty strings so the host never receives a dangling pointer.
#[inline]
pub fn str_ptr_len(s: &str) -> (usize, usize) {
    if s.is_empty() {
        (0, 0)
    } else {
        (s.as_ptr() as usize, s.len())
    }
}

/// Read a string of known length from Wasm linear memory.
///
/// # Safety
/// `ptr` must point to a valid, readable region of at least `len` bytes
/// within the Wasm linear memory.
pub unsafe fn read_string(ptr: usize, len: usize) -> String {
    let bytes = std::slice::from_raw_parts(ptr as *const u8, len);
    String::from_utf8_lossy(bytes).to_string()
}

/// Write a string into Wasm linear memory via the global allocator.
///
/// Returns `(pointer, length)`. The caller must free via `dealloc`.
pub fn write_string(s: &str) -> (usize, usize) {
    let bytes = s.as_bytes();
    let len = bytes.len();
    if len == 0 {
        return (0, 0);
    }
    let layout = std::alloc::Layout::from_size_align(len, 1).unwrap();
    let ptr = unsafe { std::alloc::alloc(layout) };
    unsafe { std::ptr::copy_nonoverlapping(bytes.as_ptr(), ptr, len) }
    (ptr as usize, len)
}

/// Write a null-terminated UTF-8 string into Wasm linear memory (allocating `len + 1` bytes).
pub fn write_string_null_terminated(s: &str) -> (usize, usize) {
    let bytes = s.as_bytes();
    let len = bytes.len();
    let layout = std::alloc::Layout::from_size_align(len + 1, 1).unwrap();
    let ptr = unsafe { std::alloc::alloc(layout) };
    unsafe {
        if len > 0 {
            std::ptr::copy_nonoverlapping(bytes.as_ptr(), ptr, len);
        }
        std::ptr::write(ptr.add(len), 0u8);
    }
    (ptr as usize, len)
}
