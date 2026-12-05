//! krwin-toolkit: Kotlin/Rust Windowing Toolkit
//!
//! Native windowing library for Kotlin/Native and Kotlin/JVM using:
//! - winit for window management (Wayland/X11)
//! - glutin for OpenGL context
//! - smithay-clipboard for Wayland clipboard

mod windowing;

pub use windowing::*;

uniffi::setup_scaffolding!();
