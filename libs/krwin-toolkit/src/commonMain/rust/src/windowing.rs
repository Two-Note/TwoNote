//! Native windowing module for desktop platforms (Wayland/X11)
//! This module provides a winit-based window with OpenGL context via glutin.

use std::collections::VecDeque;
use std::ffi::{CStr, CString, c_char, c_void};
use std::num::NonZeroU32;
use std::sync::{Arc, Mutex, OnceLock};

use glutin::config::{Config, ConfigTemplateBuilder};
use glutin::context::{ContextApi, ContextAttributesBuilder, PossiblyCurrentContext, Version};
use glutin::display::{Display, GetGlDisplay};
use glutin::prelude::*;
use glutin::surface::{Surface, SurfaceAttributesBuilder, SwapInterval, WindowSurface};
use glutin_winit::{DisplayBuilder, GlWindow};
use raw_window_handle::HasWindowHandle;
use winit::application::ApplicationHandler;
use winit::dpi::LogicalSize;
use winit::event::{ElementState, MouseButton, WindowEvent};
use winit::event_loop::{ActiveEventLoop, EventLoop};
use winit::keyboard::ModifiersState;
use winit::platform::pump_events::{EventLoopExtPumpEvents, PumpStatus};
use winit::platform::scancode::PhysicalKeyExtScancode;
#[cfg(target_os = "linux")]
use winit::platform::wayland::{EventLoopBuilderExtWayland, WindowAttributesExtWayland};
#[cfg(target_os = "linux")]
use winit::platform::x11::EventLoopBuilderExtX11;
use winit::window::{Window, WindowAttributes, WindowId};

// Clipboard support for Wayland
#[cfg(target_os = "linux")]
use raw_window_handle::{HasDisplayHandle, RawDisplayHandle};
#[cfg(target_os = "linux")]
use smithay_clipboard::Clipboard;

// ============================================================================
// Global GL Display for extern "C" getProcAddress function
// ============================================================================

/// Global storage for the GL display, needed for the extern "C" getProcAddress function
/// that Skia will call. This is a limitation of C function pointers - they can't capture
/// state, so we need global storage.
static GLOBAL_GL_DISPLAY: OnceLock<Mutex<Option<Display>>> = OnceLock::new();

fn set_global_gl_display(display: Display) {
    let mutex = GLOBAL_GL_DISPLAY.get_or_init(|| Mutex::new(None));
    let mut guard = mutex.lock().unwrap();
    *guard = Some(display);
}

fn clear_global_gl_display() {
    if let Some(mutex) = GLOBAL_GL_DISPLAY.get() {
        let mut guard = mutex.lock().unwrap();
        *guard = None;
    }
}

/// C-compatible function for Skia to call to resolve GL function addresses.
/// This function has the signature expected by GLAssembledInterface.createFromNativePointers:
/// `fn(ctx: *const c_void, name: *const c_char) -> *const c_void`
///
/// Note: The ctx parameter is ignored - we use the global display instead.
#[unsafe(no_mangle)]
pub extern "C" fn skia_get_gl_proc_address(
    _ctx: *const c_void,
    name: *const c_char,
) -> *const c_void {
    if name.is_null() {
        return std::ptr::null();
    }

    let c_str = unsafe { CStr::from_ptr(name) };

    if let Some(mutex) = GLOBAL_GL_DISPLAY.get() {
        if let Ok(guard) = mutex.lock() {
            if let Some(display) = guard.as_ref() {
                let ptr = display.get_proc_address(c_str);
                return ptr as *const c_void;
            }
        }
    }

    std::ptr::null()
}

/// Get the address of the skia_get_gl_proc_address function.
/// This can be passed to Skia's GLAssembledInterface.createFromNativePointers().
#[uniffi::export]
pub fn get_gl_proc_address_fn_ptr() -> u64 {
    skia_get_gl_proc_address as *const () as u64
}

// ============================================================================
// UniFFI-exported types for input events
// ============================================================================

#[derive(uniffi::Enum, Clone, Debug)]
pub enum NativePointerEventType {
    Press,
    Release,
    Move,
    Enter,
    Exit,
    Scroll,
}

#[derive(uniffi::Enum, Clone, Debug)]
pub enum NativeMouseButton {
    Left,
    Right,
    Middle,
    Back,
    Forward,
    Other,
}

#[derive(uniffi::Record, Clone, Debug)]
pub struct NativePointerEvent {
    pub event_type: NativePointerEventType,
    pub x: f64,
    pub y: f64,
    pub button: NativeMouseButton,
    pub scroll_delta_x: f64,
    pub scroll_delta_y: f64,
}

/// Modifier flags for keyboard events
/// These match common modifier bit patterns
pub const MODIFIER_SHIFT: u32 = 1 << 0;
pub const MODIFIER_CTRL: u32 = 1 << 1;
pub const MODIFIER_ALT: u32 = 1 << 2;
pub const MODIFIER_META: u32 = 1 << 3; // Super/Win/Cmd key
pub const MODIFIER_ALT_GR: u32 = 1 << 4; // ISO_Level3_Shift / AltGr

#[derive(uniffi::Record, Clone, Debug)]
pub struct NativeKeyEvent {
    pub key_code: u32,
    pub is_pressed: bool,
    pub modifiers: u32,
}

#[derive(uniffi::Record, Clone, Debug)]
pub struct NativeCharEvent {
    pub character: String,
    pub modifiers: u32,
}

#[derive(uniffi::Record, Clone, Debug)]
pub struct NativeWindowSize {
    pub width: u32,
    pub height: u32,
    pub framebuffer_width: u32,
    pub framebuffer_height: u32,
    pub scale_factor: f64,
}

#[derive(uniffi::Enum, Clone, Debug)]
pub enum NativeEvent {
    Pointer { event: NativePointerEvent },
    Key { event: NativeKeyEvent },
    Char { event: NativeCharEvent },
    Resize { size: NativeWindowSize },
    CloseRequested,
    RedrawRequested,
    FocusChanged { focused: bool },
}

// ============================================================================
// Internal app state for winit event handling
// ============================================================================

struct WaylandAppState {
    window: Option<Arc<Window>>,
    gl_config: Option<Config>,
    gl_context: Option<PossiblyCurrentContext>,
    gl_surface: Option<Surface<WindowSurface>>,
    gl_display: Option<Display>,
    events: VecDeque<NativeEvent>,
    cursor_pos: (f64, f64),
    should_close: bool,
    window_size: NativeWindowSize,
    current_modifiers: ModifiersState,
    alt_graph_pressed: bool,
}

impl WaylandAppState {
    fn new() -> Self {
        Self {
            window: None,
            gl_config: None,
            gl_context: None,
            gl_surface: None,
            gl_display: None,
            events: VecDeque::new(),
            cursor_pos: (0.0, 0.0),
            should_close: false,
            window_size: NativeWindowSize {
                width: 800,
                height: 600,
                framebuffer_width: 800,
                framebuffer_height: 600,
                scale_factor: 1.0,
            },
            current_modifiers: ModifiersState::empty(),
            alt_graph_pressed: false,
        }
    }

    /// Convert winit modifiers to our bitmask
    fn modifiers_to_u32(&self) -> u32 {
        let mut result = 0u32;
        if self.current_modifiers.shift_key() {
            result |= MODIFIER_SHIFT;
        }
        if self.current_modifiers.control_key() {
            result |= MODIFIER_CTRL;
        }
        if self.current_modifiers.alt_key() {
            result |= MODIFIER_ALT;
        }
        if self.current_modifiers.super_key() {
            result |= MODIFIER_META;
        }
        if self.alt_graph_pressed {
            result |= MODIFIER_ALT_GR;
        }
        result
    }
}

impl ApplicationHandler for WaylandAppState {
    fn resumed(&mut self, _event_loop: &ActiveEventLoop) {
        // Window is already created during initialization
    }

    fn window_event(
        &mut self,
        _event_loop: &ActiveEventLoop,
        _window_id: WindowId,
        event: WindowEvent,
    ) {
        match event {
            WindowEvent::CloseRequested => {
                self.should_close = true;
                self.events.push_back(NativeEvent::CloseRequested);
            }
            WindowEvent::Resized(physical_size) => {
                if let Some(window) = &self.window {
                    let scale = window.scale_factor();
                    self.window_size = NativeWindowSize {
                        width: (physical_size.width as f64 / scale).round() as u32,
                        height: (physical_size.height as f64 / scale).round() as u32,
                        framebuffer_width: physical_size.width,
                        framebuffer_height: physical_size.height,
                        scale_factor: scale,
                    };

                    // Resize the GL surface
                    if let (Some(surface), Some(context)) = (&self.gl_surface, &self.gl_context) {
                        surface.resize(
                            context,
                            NonZeroU32::new(physical_size.width).unwrap_or(NonZeroU32::MIN),
                            NonZeroU32::new(physical_size.height).unwrap_or(NonZeroU32::MIN),
                        );
                    }

                    self.events.push_back(NativeEvent::Resize {
                        size: self.window_size.clone(),
                    });
                }
            }
            WindowEvent::ScaleFactorChanged { scale_factor, .. } => {
                if let Some(window) = &self.window {
                    let size = window.inner_size();
                    self.window_size = NativeWindowSize {
                        width: (size.width as f64 / scale_factor).round() as u32,
                        height: (size.height as f64 / scale_factor).round() as u32,
                        framebuffer_width: size.width,
                        framebuffer_height: size.height,
                        scale_factor,
                    };

                    if let (Some(surface), Some(context)) = (&self.gl_surface, &self.gl_context) {
                        surface.resize(
                            context,
                            NonZeroU32::new(size.width).unwrap_or(NonZeroU32::MIN),
                            NonZeroU32::new(size.height).unwrap_or(NonZeroU32::MIN),
                        );
                    }

                    self.events.push_back(NativeEvent::Resize {
                        size: self.window_size.clone(),
                    });
                }
            }
            WindowEvent::CursorMoved { position, .. } => {
                // position is in physical pixels, convert to logical
                let scale = self.window_size.scale_factor;
                self.cursor_pos = (position.x / scale, position.y / scale);
                self.events.push_back(NativeEvent::Pointer {
                    event: NativePointerEvent {
                        event_type: NativePointerEventType::Move,
                        x: self.cursor_pos.0,
                        y: self.cursor_pos.1,
                        button: NativeMouseButton::Left,
                        scroll_delta_x: 0.0,
                        scroll_delta_y: 0.0,
                    },
                });
            }
            WindowEvent::CursorEntered { .. } => {
                self.events.push_back(NativeEvent::Pointer {
                    event: NativePointerEvent {
                        event_type: NativePointerEventType::Enter,
                        x: self.cursor_pos.0,
                        y: self.cursor_pos.1,
                        button: NativeMouseButton::Left,
                        scroll_delta_x: 0.0,
                        scroll_delta_y: 0.0,
                    },
                });
            }
            WindowEvent::CursorLeft { .. } => {
                self.events.push_back(NativeEvent::Pointer {
                    event: NativePointerEvent {
                        event_type: NativePointerEventType::Exit,
                        x: self.cursor_pos.0,
                        y: self.cursor_pos.1,
                        button: NativeMouseButton::Left,
                        scroll_delta_x: 0.0,
                        scroll_delta_y: 0.0,
                    },
                });
            }
            WindowEvent::MouseInput { state, button, .. } => {
                let event_type = match state {
                    ElementState::Pressed => NativePointerEventType::Press,
                    ElementState::Released => NativePointerEventType::Release,
                };
                let native_button = match button {
                    MouseButton::Left => NativeMouseButton::Left,
                    MouseButton::Right => NativeMouseButton::Right,
                    MouseButton::Middle => NativeMouseButton::Middle,
                    MouseButton::Back => NativeMouseButton::Back,
                    MouseButton::Forward => NativeMouseButton::Forward,
                    MouseButton::Other(_) => NativeMouseButton::Other,
                };
                self.events.push_back(NativeEvent::Pointer {
                    event: NativePointerEvent {
                        event_type,
                        x: self.cursor_pos.0,
                        y: self.cursor_pos.1,
                        button: native_button,
                        scroll_delta_x: 0.0,
                        scroll_delta_y: 0.0,
                    },
                });
            }
            WindowEvent::MouseWheel { delta, .. } => {
                let (dx, dy) = match delta {
                    winit::event::MouseScrollDelta::LineDelta(x, y) => {
                        (x as f64 * 20.0, y as f64 * 20.0)
                    }
                    winit::event::MouseScrollDelta::PixelDelta(pos) => (pos.x, pos.y),
                };
                self.events.push_back(NativeEvent::Pointer {
                    event: NativePointerEvent {
                        event_type: NativePointerEventType::Scroll,
                        x: self.cursor_pos.0,
                        y: self.cursor_pos.1,
                        button: NativeMouseButton::Left,
                        scroll_delta_x: dx,
                        scroll_delta_y: dy,
                    },
                });
            }
            WindowEvent::ModifiersChanged(modifiers) => {
                self.current_modifiers = modifiers.state();
            }
            WindowEvent::KeyboardInput { event, .. } => {
                if matches!(
                    event.logical_key,
                    winit::keyboard::Key::Named(winit::keyboard::NamedKey::AltGraph)
                ) {
                    self.alt_graph_pressed = event.state == ElementState::Pressed;
                }
                let modifiers = self.modifiers_to_u32();

                // Prefer XKB-mapped logical named keys (for layouts like Neoqwertz layer-4 arrows)
                // and fall back to physical evdev scancode.
                let key_code = match &event.logical_key {
                    winit::keyboard::Key::Named(named) => match named {
                        winit::keyboard::NamedKey::Escape => 1,
                        winit::keyboard::NamedKey::Backspace => 14,
                        winit::keyboard::NamedKey::Tab => 15,
                        winit::keyboard::NamedKey::Enter => 28,
                        winit::keyboard::NamedKey::Space => 57,
                        winit::keyboard::NamedKey::Home => 102,
                        winit::keyboard::NamedKey::ArrowUp => 103,
                        winit::keyboard::NamedKey::PageUp => 104,
                        winit::keyboard::NamedKey::ArrowLeft => 105,
                        winit::keyboard::NamedKey::ArrowRight => 106,
                        winit::keyboard::NamedKey::End => 107,
                        winit::keyboard::NamedKey::ArrowDown => 108,
                        winit::keyboard::NamedKey::PageDown => 109,
                        winit::keyboard::NamedKey::Delete => 111,
                        // Don't leak XKB level-3/level-5 shift keys (e.g. AltGr / Neoqwertz Layer 4)
                        // as physical AltRight/CapsLock to Compose.
                        winit::keyboard::NamedKey::AltGraph => 0,
                        _ => event.physical_key.to_scancode().unwrap_or(0),
                    },
                    winit::keyboard::Key::Unidentified(_) => 0,
                    _ => event.physical_key.to_scancode().unwrap_or(0),
                };

                // Send key event (for key up/down)
                self.events.push_back(NativeEvent::Key {
                    event: NativeKeyEvent {
                        key_code,
                        is_pressed: event.state == ElementState::Pressed,
                        modifiers,
                    },
                });

                // Send character event for text input (only on key press, not release)
                // In winit 0.30+, text comes from the `text` field of the keyboard event
                if event.state == ElementState::Pressed {
                    if let Some(text) = &event.text {
                        let text_str = text.as_str();
                        if !text_str.is_empty() {
                            self.events.push_back(NativeEvent::Char {
                                event: NativeCharEvent {
                                    character: text_str.to_string(),
                                    modifiers,
                                },
                            });
                        }
                    }
                }
            }
            WindowEvent::Focused(focused) => {
                if !focused {
                    self.alt_graph_pressed = false;
                }
                self.events.push_back(NativeEvent::FocusChanged { focused });
            }
            WindowEvent::RedrawRequested => {
                self.events.push_back(NativeEvent::RedrawRequested);
            }
            _ => {}
        }
    }
}

// ============================================================================
// UniFFI-exported Window object
// ============================================================================

#[derive(uniffi::Object)]
pub struct NativeWindow {
    // Guarded by Mutex (rather than RefCell) so accidental cross-thread calls cannot cause UB.
    state: Mutex<WaylandAppState>,
    event_loop: Mutex<Option<EventLoop<()>>>,
    #[cfg(target_os = "linux")]
    clipboard: Mutex<Option<Clipboard>>,
}

// Safety: EventLoop must only be pumped from the thread that owns the window;
// Mutex ensures no unsynchronized access across threads.
unsafe impl Send for NativeWindow {}
unsafe impl Sync for NativeWindow {}

#[derive(uniffi::Error, Debug, thiserror::Error)]
pub enum WindowError {
    #[error("Window creation failed: {msg}")]
    CreationFailed { msg: String },
    #[error("GL error: {msg}")]
    GlError { msg: String },
    #[error("Not initialized: {msg}")]
    NotInitialized { msg: String },
}

#[uniffi::export]
impl NativeWindow {
    #[uniffi::constructor]
    pub fn new(width: u32, height: u32, title: String) -> Result<Arc<Self>, WindowError> {
        // Create event loop with any_thread support for JVM/JNA compatibility
        // winit requires the event loop to be created on the main thread by default,
        // but when called from JVM/JNA, we're on a different thread.
        #[cfg(target_os = "linux")]
        let event_loop = {
            let mut builder = EventLoop::builder();
            // Enable any_thread for both Wayland and X11
            EventLoopBuilderExtWayland::with_any_thread(&mut builder, true);
            EventLoopBuilderExtX11::with_any_thread(&mut builder, true);
            builder.build().map_err(|e| WindowError::CreationFailed {
                msg: format!("Failed to create event loop: {}", e),
            })?
        };

        #[cfg(not(target_os = "linux"))]
        let event_loop = EventLoop::new().map_err(|e| WindowError::CreationFailed {
            msg: format!("Failed to create event loop: {}", e),
        })?;

        // Create window attributes
        let window_attrs = WindowAttributes::default()
            .with_title(&title)
            .with_inner_size(LogicalSize::new(width, height))
            .with_transparent(false);
        #[cfg(target_os = "linux")]
        let window_attrs = {
            let app_id = title.to_lowercase();
            window_attrs.with_name(app_id.clone(), app_id)
        };

        // Configure OpenGL
        let template = ConfigTemplateBuilder::new()
            .with_alpha_size(8)
            .with_transparency(false);

        // Create display and window
        let display_builder = DisplayBuilder::new().with_window_attributes(Some(window_attrs));

        let (window, gl_config) = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            display_builder.build(&event_loop, template, |configs| {
                configs
                    .reduce(|accum, config| {
                        // Pick config with most samples for better quality
                        if config.num_samples() > accum.num_samples() {
                            config
                        } else {
                            accum
                        }
                    })
                    .expect("glutin config picker called with empty configs")
            })
        }))
        .map_err(|_| WindowError::CreationFailed {
            msg: "No suitable GL/EGL config available".to_string(),
        })?
        .map_err(|e| WindowError::CreationFailed {
            msg: format!("Failed to build display: {}", e),
        })?;

        let window = window.ok_or_else(|| WindowError::CreationFailed {
            msg: "No window created".to_string(),
        })?;
        let window = Arc::new(window);

        let gl_display = gl_config.display();

        // Create GL context
        let raw_window_handle = window
            .window_handle()
            .map_err(|e| WindowError::CreationFailed {
                msg: format!("Failed to get window handle: {}", e),
            })?
            .as_raw();
        let context_attrs = ContextAttributesBuilder::new()
            .with_context_api(ContextApi::OpenGl(Some(Version::new(3, 3))))
            .build(Some(raw_window_handle));

        let not_current_context = unsafe {
            gl_display
                .create_context(&gl_config, &context_attrs)
                .map_err(|e| WindowError::GlError {
                    msg: format!("Failed to create GL context: {}", e),
                })?
        };

        // Create surface
        let surface_attrs = window
            .build_surface_attributes(SurfaceAttributesBuilder::new())
            .map_err(|e| WindowError::CreationFailed {
                msg: format!("Failed to build surface attributes: {}", e),
            })?;

        let gl_surface = unsafe {
            gl_display
                .create_window_surface(&gl_config, &surface_attrs)
                .map_err(|e| WindowError::GlError {
                    msg: format!("Failed to create GL surface: {}", e),
                })?
        };

        // Make context current
        let gl_context =
            not_current_context
                .make_current(&gl_surface)
                .map_err(|e| WindowError::GlError {
                    msg: format!("Failed to make context current: {}", e),
                })?;

        // Try to enable vsync
        let _ = gl_surface
            .set_swap_interval(&gl_context, SwapInterval::Wait(NonZeroU32::new(1).unwrap()));

        // Get initial size
        let physical_size = window.inner_size();
        let scale = window.scale_factor();
        let window_size = NativeWindowSize {
            width: (physical_size.width as f64 / scale).round() as u32,
            height: (physical_size.height as f64 / scale).round() as u32,
            framebuffer_width: physical_size.width,
            framebuffer_height: physical_size.height,
            scale_factor: scale,
        };

        let mut state = WaylandAppState::new();

        // Initialize Wayland clipboard if we're on Wayland
        #[cfg(target_os = "linux")]
        let clipboard = {
            let mut cb = None;
            if let Ok(display_handle) = window.display_handle() {
                if let RawDisplayHandle::Wayland(wayland_handle) = display_handle.as_raw() {
                    let display_ptr = wayland_handle.display.as_ptr() as *mut c_void;
                    // Safety: display_ptr is valid as long as the window exists
                    cb = Some(unsafe { Clipboard::new(display_ptr) });
                    eprintln!("Wayland clipboard initialized");
                }
            }
            cb
        };

        // Store display globally only after all fallible GL/window setup succeeds
        set_global_gl_display(gl_display.clone());

        state.window = Some(window);
        state.gl_config = Some(gl_config);
        state.gl_context = Some(gl_context);
        state.gl_surface = Some(gl_surface);
        state.gl_display = Some(gl_display);
        state.window_size = window_size;

        Ok(Arc::new(Self {
            state: Mutex::new(state),
            event_loop: Mutex::new(Some(event_loop)),
            #[cfg(target_os = "linux")]
            clipboard: Mutex::new(clipboard),
        }))
    }

    /// Poll for window events (non-blocking).
    /// Returns true if the app should continue, false if it should exit.
    pub fn poll_events(&self) -> bool {
        self.poll_events_timeout(0)
    }

    /// Poll for window events, blocking up to `timeout_ms` when idle.
    /// Returns true if the app should continue, false if it should exit.
    pub fn poll_events_timeout(&self, timeout_ms: u32) -> bool {
        let mut event_loop_opt = self.event_loop.lock().unwrap();
        let mut state = self.state.lock().unwrap();

        if let Some(event_loop) = event_loop_opt.as_mut() {
            let timeout = std::time::Duration::from_millis(timeout_ms as u64);
            let status = event_loop.pump_app_events(Some(timeout), &mut *state);
            match status {
                PumpStatus::Continue => !state.should_close,
                PumpStatus::Exit(_) => false,
            }
        } else {
            false
        }
    }

    /// Get all pending events and clear the queue
    pub fn get_events(&self) -> Vec<NativeEvent> {
        let mut state = self.state.lock().unwrap();
        state.events.drain(..).collect()
    }

    /// Check if window should close
    pub fn should_close(&self) -> bool {
        self.state.lock().unwrap().should_close
    }

    /// Get current window size info
    pub fn get_size(&self) -> NativeWindowSize {
        self.state.lock().unwrap().window_size.clone()
    }

    /// Swap buffers (present the frame)
    pub fn swap_buffers(&self) -> Result<(), WindowError> {
        let state = self.state.lock().unwrap();
        if let (Some(surface), Some(context)) = (&state.gl_surface, &state.gl_context) {
            surface
                .swap_buffers(context)
                .map_err(|e| WindowError::GlError {
                    msg: format!("Failed to swap buffers: {}", e),
                })?;
        }
        Ok(())
    }

    /// Request a redraw
    pub fn request_redraw(&self) {
        let state = self.state.lock().unwrap();
        if let Some(window) = &state.window {
            window.request_redraw();
        }
    }

    /// Make the GL context current (needed before rendering)
    pub fn make_current(&self) -> Result<(), WindowError> {
        let state = self.state.lock().unwrap();
        if let (Some(surface), Some(context)) = (&state.gl_surface, &state.gl_context) {
            context
                .make_current(surface)
                .map_err(|e| WindowError::GlError {
                    msg: format!("Failed to make context current: {}", e),
                })?;
        }
        Ok(())
    }

    /// Get a GL function pointer by name (for Skia initialization)
    /// Returns 0 if the function is not found
    pub fn get_proc_address(&self, name: String) -> u64 {
        let state = self.state.lock().unwrap();
        if let Some(display) = &state.gl_display {
            let Ok(c_name) = CString::new(name) else {
                return 0;
            };
            let ptr = display.get_proc_address(c_name.as_c_str());
            ptr as u64
        } else {
            0
        }
    }

    /// Set window title
    pub fn set_title(&self, title: String) {
        let state = self.state.lock().unwrap();
        if let Some(window) = &state.window {
            window.set_title(&title);
        }
    }

    /// Set window size
    pub fn set_size(&self, width: u32, height: u32) {
        let state = self.state.lock().unwrap();
        if let Some(window) = &state.window {
            let _ = window.request_inner_size(LogicalSize::new(width, height));
        }
    }

    /// Initiate a window drag operation.
    /// This starts an interactive move, letting the window manager handle the drag.
    /// Must be called in response to a pointer press event.
    pub fn drag_window(&self) -> Result<(), WindowError> {
        let state = self.state.lock().unwrap();
        if let Some(window) = &state.window {
            window
                .drag_window()
                .map_err(|e| WindowError::NotInitialized {
                    msg: format!("Failed to start window drag: {}", e),
                })?;
            Ok(())
        } else {
            Err(WindowError::NotInitialized {
                msg: "Window not initialized".to_string(),
            })
        }
    }

    /// Get text from the system clipboard
    /// Returns None if clipboard is empty or not available
    pub fn clipboard_get(&self) -> Option<String> {
        #[cfg(target_os = "linux")]
        {
            let guard = self.clipboard.lock().ok()?;
            if let Some(clipboard) = guard.as_ref() {
                match clipboard.load() {
                    Ok(text) => {
                        if text.is_empty() {
                            None
                        } else {
                            Some(text)
                        }
                    }
                    Err(e) => {
                        eprintln!("Clipboard load error: {}", e);
                        None
                    }
                }
            } else {
                None
            }
        }
        #[cfg(not(target_os = "linux"))]
        {
            None
        }
    }

    /// Set text to the system clipboard
    pub fn clipboard_set(&self, text: String) {
        #[cfg(target_os = "linux")]
        {
            if let Ok(guard) = self.clipboard.lock() {
                if let Some(clipboard) = guard.as_ref() {
                    clipboard.store(text);
                }
            }
        }
        #[cfg(not(target_os = "linux"))]
        {
            let _ = text;
        }
    }

    /// Cleanup resources (call before dropping)
    pub fn cleanup(&self) {
        // Clear the global GL display since we're closing
        clear_global_gl_display();

        #[cfg(target_os = "linux")]
        if let Ok(mut guard) = self.clipboard.lock() {
            *guard = None;
        }

        // Drop GL resources
        let mut state = self.state.lock().unwrap();
        state.gl_surface = None;
        state.gl_context = None;
        state.gl_config = None;
        state.gl_display = None;
        state.window = None;
        state.should_close = true;
    }
}
