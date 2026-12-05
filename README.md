# TwoNote

TwoNote is a Kotlin Multiplatform note-taking application built with a **microkernel architecture**, targeting Android, Web, Desktop (JVM), and Server platforms.

## Documentation

For a comprehensive installation guide, please refer to the [Manual Installation Documentation](https://dhbw-se.gitlab.io/se-tinf24b6/g3-twonote/documentation/installation/manuell/).

## Architecture

The project follows a **microkernel (plugin-based) architecture** where almost all functionality is implemented as plugins. This design provides:

- **Extensibility**: New features can be added as plugins without modifying the core
- **Modularity**: Each plugin is self-contained and can be developed independently
- **Flexibility**: Plugins can be enabled/disabled and configured at runtime
- **Maintainability**: Clear separation between core kernel and feature implementations

### Project Structure

* **[/shared](./shared/src)** - The microkernel core
  - Contains the plugin API and kernel implementation in [commonMain](./shared/src/commonMain/kotlin)
  - Key components:
    - `TwoNoteKernel`: The core kernel interface
    - `PluginManager`: Handles plugin lifecycle and registration
    - `Plugin` & `AutoPlugin`: Base interfaces for plugin development
    - `PluginManifest`: Plugin metadata and capabilities

* **[/plugins](./plugins)** - Plugin modules (all features are plugins!)
  - `ui`: User interface components and screens
  - `settings`: Application settings and configuration
  - `info`: Information and about screens
  - `io`: Input/output operations and file handling

* **[/plugins-processor](./plugins-processor)** - KSP-based plugin processor
  - Handles compile-time plugin discovery and code generation

* **[/composeApp](./composeApp/src)** - Compose Multiplatform application
  - Platform-specific implementations:
    - [commonMain](./composeApp/src/commonMain/kotlin): Shared UI code
    - [androidMain](./composeApp/src/androidMain/kotlin): Android-specific code
    - [jvmMain](./composeApp/src/jvmMain/kotlin): Desktop (JVM) specific code
    - [wasmJsMain/jsMain](./composeApp/src): Web-specific code

* **[/server](./server/src/main/kotlin)** - Ktor server application

## Creating a Plugin

### Native Kotlin Multiplatform Plugins
To create a built-in plugin:

1. Create a new module under `/plugins`
2. Implement the `Plugin` or `AutoPlugin` interface
3. Define your plugin's `PluginMeta` with metadata and capabilities
4. The plugin will be automatically discovered by the plugin processor

### Dynamic WebAssembly (Rust) Plugins
See [docs/wasm-plugins.md](./docs/wasm-plugins.md) for a full guide on building, translating (`plugin_i18n`), signing, and installing Rust Wasm plugins using `twonote-wasm-sdk`.

## Building and Running

### Android Application

Build and run the Android app using the run configuration from your IDE's toolbar or from terminal:

```shell
# macOS/Linux
./gradlew :composeApp:assembleDebug

# Windows
.\gradlew.bat :composeApp:assembleDebug
```

### Desktop (JVM) Application

Run the desktop application:

```shell
# macOS/Linux
./gradlew :composeApp:run

# Windows
.\gradlew.bat :composeApp:run
```

On Linux Wayland sessions (`WAYLAND_DISPLAY` set), TwoNote launches natively on Wayland via the vendored [krwin-toolkit](./libs/krwin-toolkit) (`winit` + `glutin`) windowing backend (building on Linux requires Rust `>= 1.85` and Wayland/XKB/OpenGL dev libraries). Set `TWONOTE_FORCE_AWT=1` to fall back to standard AWT.

### Server

Run the Ktor server:

```shell
# macOS/Linux
./gradlew :server:run

# Windows
.\gradlew.bat :server:run
```

### Web Application

Run the web application:

**Wasm target** (faster, modern browsers):
```shell
# macOS/Linux
./gradlew :composeApp:wasmJsBrowserDevelopmentRun

# Windows
.\gradlew.bat :composeApp:wasmJsBrowserDevelopmentRun
```

**JS target** (supports older browsers):
```shell
# macOS/Linux
./gradlew :composeApp:jsBrowserDevelopmentRun

# Windows
.\gradlew.bat :composeApp:jsBrowserDevelopmentRun
```
## Technologies

- **[Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html)**: Cross-platform development
- **[Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform/)**: Declarative UI framework
- **[Kotlin/Wasm](https://kotl.in/wasm/)**: WebAssembly support for web targets
- **[Ktor](https://ktor.io/)**: Server-side framework
- **KSP (Kotlin Symbol Processing)**: Compile-time plugin processing
- **[krwin-toolkit](https://github.com/okhsunrog/krwin-toolkit)** (from [ComposeMultiplatformWaylandDemo](https://github.com/okhsunrog/ComposeMultiplatformWaylandDemo)): Native Linux Wayland windowing & OpenGL context for Compose Desktop (vendored in [libs/krwin-toolkit](./libs/krwin-toolkit) with local XKB key-mapping adjustments)
