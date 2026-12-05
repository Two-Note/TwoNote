use std::sync::Mutex;
use crate::Plugin;

/// Global singleton storing the active plugin instance.
///
/// Set during `plugin_load`, cleared during `plugin_unload`.
/// Used by exported FFI functions to dispatch to the plugin.
static PLUGIN: Mutex<Option<Box<dyn Plugin>>> = Mutex::new(None);

/// Store the plugin instance (called during `plugin_load`).
pub fn set(plugin: Box<dyn Plugin>) {
    *PLUGIN.lock().unwrap() = Some(plugin);
}

/// Remove and return the plugin instance (called during `plugin_unload`).
pub fn take() -> Option<Box<dyn Plugin>> {
    PLUGIN.lock().unwrap().take()
}

/// Access the plugin instance mutably for dispatching.
///
/// Releases the mutex while executing `f` to avoid deadlocks on re-entrant calls.
/// Returns `None` if no plugin is loaded.
pub fn with_mut<F, R>(f: F) -> Option<R>
where
    F: FnOnce(&mut dyn Plugin) -> R,
{
    let mut plugin = PLUGIN.lock().unwrap().take()?;
    let result = f(plugin.as_mut());
    let mut guard = PLUGIN.lock().unwrap();
    if guard.is_none() {
        *guard = Some(plugin);
    }
    Some(result)
}
