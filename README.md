# TwoNote

TwoNote is a Kotlin Multiplatform note-taking application built with a **microkernel architecture**, targeting Android, Web, Desktop (JVM), and Server platforms.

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

To create a new plugin:

1. Create a new module under `/plugins`
2. Implement the `Plugin` or `AutoPlugin` interface
3. Define your plugin's `PluginManifest` with metadata and capabilities
4. The plugin will be automatically discovered by the plugin processor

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
- on Windows
  ```shell
  .\gradlew.bat :composeApp:assembleDebug
  ```

### Build and Run Desktop (JVM) Application

To build and run the development version of the desktop app, use the run configuration from the run widget
in your IDE’s toolbar or run it directly from the terminal:

- on macOS/Linux
  ```shell
  ./gradlew :composeApp:run
  ```
- on Windows
  ```shell
  .\gradlew.bat :composeApp:run
  ```

### Build and Run Server

To build and run the development version of the server, use the run configuration from the run widget
in your IDE’s toolbar or run it directly from the terminal:

- on macOS/Linux
  ```shell
  ./gradlew :server:run
  ```
- on Windows
  ```shell
  .\gradlew.bat :server:run
  ```

### Build and Run Web Application

To build and run the development version of the web app, use the run configuration from the run widget
in your IDE's toolbar or run it directly from the terminal:

- for the Wasm target (faster, modern browsers):
    - on macOS/Linux
      ```shell
      ./gradlew :composeApp:wasmJsBrowserDevelopmentRun
      ```
    - on Windows
      ```shell
      .\gradlew.bat :composeApp:wasmJsBrowserDevelopmentRun
      ```
- for the JS target (slower, supports older browsers):
    - on macOS/Linux
      ```shell
      ./gradlew :composeApp:jsBrowserDevelopmentRun
      ```
    - on Windows
      ```shell
      .\gradlew.bat :composeApp:jsBrowserDevelopmentRun
      ```

## Technologies

- **[Kotlin Multiplatform](https://www.jetbrains.com/help/kotlin-multiplatform-dev/get-started.html)**: Cross-platform development
- **[Compose Multiplatform](https://github.com/JetBrains/compose-multiplatform/)**: Declarative UI framework
- **[Kotlin/Wasm](https://kotl.in/wasm/)**: WebAssembly support for web targets
- **[Ktor](https://ktor.io/)**: Server-side framework
- **KSP (Kotlin Symbol Processing)**: Compile-time plugin processing
