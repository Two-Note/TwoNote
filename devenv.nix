{ pkgs, lib, config, inputs, ... }:

{
  # Java 21 toolchain configuration (matching Gradle jvmToolchain(21))
  languages.java = {
    enable = true;
    jdk.package = pkgs.jdk21;
    gradle.enable = false; # We use ./gradlew wrapper
  };

  # Reproducible Rust toolchain, including every target Gobley builds.
  languages.rust = {
    enable = true;
    toolchainFile = ./rust/rust-toolchain.toml;
  };

  # Android SDK configuration for mobile builds
  android = {
    enable = true;
    platforms.version = [ "36" ];
    buildTools.version = [ "35.0.0" ];
    ndk = {
      enable = true;
      version = [ "27.0.12077973" ];
    };
  };

  # Additional CLI tools for development, native builds and packaging
  packages = with pkgs; [
    git
    pkg-config
    curl
    unzip
    nodejs
    podman-compose
    dpkg
    fakeroot
    binutils
    skopeo
    python3
  ];

  # Environment variables
  env = {
    RUST_BACKTRACE = "1";
  };

  # Helper scripts for multiplatform building, testing, CI parity, and documentation
  scripts = {
    # ─── Building Platforms ──────────────────────────────────────────────────
    build-desktop = {
      description = "Package the desktop application for the current OS";
      packages = lib.optionals pkgs.stdenv.hostPlatform.isLinux [
        pkgs.dpkg
        pkgs.fakeroot
      ];
      exec = ''
        set -euo pipefail
        echo "🖥️  Building Desktop application package..."
        ./gradlew :composeApp:packageDistributionForCurrentOS
        echo "✅ Desktop build finished! Package available in composeApp/build/compose/binaries/main/"
      '';
    };

    build-server.exec = ''
      set -euo pipefail
      echo "⚙️  Building Server JAR..."
      ./gradlew :server:build -x test
      echo "✅ Server build finished! JAR available in server/build/libs/"
    '';

    build-web-js.exec = ''
      set -euo pipefail
      echo "🌐 Building Web (JS) distribution..."
      ./gradlew :composeApp:jsBrowserDistribution
      echo "✅ Web (JS) build finished! Files available in composeApp/build/dist/js/productionExecutable/"
    '';

    build-web-wasm.exec = ''
      set -euo pipefail
      echo "⚡ Building Web (Wasm) distribution..."
      ./gradlew :composeApp:wasmJsBrowserDistribution
      echo "✅ Web (Wasm) build finished! Files available in composeApp/build/dist/wasmJs/productionExecutable/"
    '';

    build-android.exec = ''
      set -euo pipefail
      echo "📱 Building Android debug APK..."
      ./gradlew :composeApp:assembleDebug
      echo "✅ Android build finished! APK available in composeApp/build/outputs/apk/debug/"
    '';

    build-all.exec = ''
      set -euo pipefail
      echo "🚀 Building all platforms..."
      build-desktop
      build-server
      build-web-js
      build-web-wasm
      build-android
      echo "🎉 All platform builds completed successfully!"
    '';

    # ─── OCI Container Images (Nix) ──────────────────────────────────────────
    build-oci-server.exec = ''
      set -euo pipefail
      echo "📦 Building Server OCI image..."
      ./gradlew :server:installDist --no-daemon -x test
      nix-build nix/oci.nix -A server \
        --arg distPath ./server/build/install/server \
        --argstr tag "''${1:-dev}" \
        -o result-server.tar.gz
      echo "✅ Server OCI image built: result-server.tar.gz"
    '';

    build-oci-frontend.exec = ''
      set -euo pipefail
      echo "📦 Building Frontend OCI image..."
      ./gradlew :composeApp:wasmJsBrowserDistribution --no-daemon -x test
      nix-build nix/oci.nix -A frontend \
        --arg distPath ./composeApp/build/distributions/wasm \
        --argstr tag "''${1:-dev}" \
        -o result-frontend.tar.gz
      echo "✅ Frontend OCI image built: result-frontend.tar.gz"
    '';

    build-oci.exec = ''
      set -euo pipefail
      build-oci-server "$@"
      build-oci-frontend "$@"
    '';

    # ─── Running Applications Locally ────────────────────────────────────────
    run-desktop.exec = ''
      set -euo pipefail
      echo "🖥️  Starting Desktop application..."
      ./gradlew :composeApp:run
    '';

    run-server.exec = ''
      set -euo pipefail
      echo "⚙️  Starting Server..."
      ./gradlew :server:run
    '';

    run-web-js.exec = ''
      set -euo pipefail
      echo "🌐 Starting Web (JS) development server..."
      ./gradlew :composeApp:jsBrowserDevelopmentRun
    '';

    run-web-wasm.exec = ''
      set -euo pipefail
      echo "⚡ Starting Web (Wasm) development server..."
      ./gradlew :composeApp:wasmJsBrowserDevelopmentRun
    '';

    run-android.exec = ''
      set -euo pipefail
      PORT="''${NGINX_PORT:-8090}"
      OIDC_PORT="''${OIDC_PORT:-9400}"

      if ! adb get-state >/dev/null 2>&1; then
        echo "Expected one connected Android device or running emulator."
        adb devices
        exit 1
      fi

      echo "Forwarding Android localhost:$PORT and localhost:$OIDC_PORT to host..."
      adb reverse "tcp:$PORT" "tcp:$PORT"
      adb reverse "tcp:$OIDC_PORT" "tcp:$OIDC_PORT"
      echo "Building TwoNote..."
      ./gradlew :composeApp:assembleDebug

      APK="composeApp/build/outputs/apk/debug/composeApp-debug.apk"
      echo "Installing TwoNote..."
      if ! INSTALL_OUTPUT=$(adb install -r "$APK" 2>&1); then
        if echo "$INSTALL_OUTPUT" | grep -q "INSTALL_FAILED_UPDATE_INCOMPATIBLE"; then
          echo "Existing app uses a different debug signature; uninstalling it first..."
          adb uninstall org.twonote.twonote
          adb install "$APK"
        else
          echo "$INSTALL_OUTPUT"
          exit 1
        fi
      else
        echo "$INSTALL_OUTPUT"
      fi

      echo "Launching TwoNote..."
      adb shell am start -n org.twonote.twonote/.MainActivity
    '';

    # ─── Testing ─────────────────────────────────────────────────────────────
    test-unit.exec = ''
      set -euo pipefail
      echo "🧪 Running unit tests (jvmTest)..."
      ./gradlew jvmTest
      echo "✅ Unit tests passed!"
    '';

    test-rust.exec = ''
      set -euo pipefail
      echo "🦀 Running Rust twonote-crdt unit tests..."
      cargo test --manifest-path rust/Cargo.toml
      echo "✅ Rust tests passed!"
    '';

    test-wasm-sdk.exec = ''
      set -euo pipefail
      echo "🦀 Running Rust wasm-sdk unit tests and building wasm32 examples..."
      cargo build --manifest-path wasm-sdk/Cargo.toml --release --target wasm32-unknown-unknown --examples
      cargo test --manifest-path wasm-sdk/Cargo.toml
      echo "✅ Rust wasm-sdk tests and build passed!"
    '';

    wasm-sign.exec = ''
      set -euo pipefail
      if [ $# -lt 1 ]; then
        echo "Usage: wasm-sign <input.wasm> [output.wasm]"
        exit 1
      fi
      INPUT="$1"
      OUTPUT="''${2:-$INPUT}"
      KEY_DIR="''${XDG_DATA_HOME:-$HOME/.local/share}/twonote"
      KEY_FILE="$KEY_DIR/dev-signing-key.pem"
      mkdir -p "$KEY_DIR"
      if [ ! -f "$KEY_FILE" ]; then
        echo "🔑 Generating persistent dev Ed25519 signing key at $KEY_FILE"
        openssl genpkey -algorithm Ed25519 -out "$KEY_FILE"
      fi
      python3 - "$INPUT" "$OUTPUT" "$KEY_FILE" <<'PY'
import base64, json, os, subprocess, sys, tempfile

in_path, out_path, key_file = sys.argv[1], sys.argv[2], sys.argv[3]
raw = open(in_path, "rb").read()
assert raw[:4] == b"\x00asm", "Not a valid Wasm binary"

def read_varuint(b, pos):
    val, shift = 0, 0
    while True:
        byte = b[pos]; pos += 1
        val |= (byte & 0x7F) << shift
        if not (byte & 0x80):
            return val, pos
        shift += 7

def varuint(n):
    out = bytearray()
    while True:
        b = n & 0x7F; n >>= 7
        if n: b |= 0x80
        out.append(b)
        if not n: return bytes(out)

clean = bytearray(raw[:8])
pos = 8
while pos < len(raw):
    start = pos
    sid = raw[pos]; pos += 1
    size, pos = read_varuint(raw, pos)
    end = pos + size
    skip = False
    if sid == 0:
        nlen, npos = read_varuint(raw, pos)
        if raw[npos:npos + nlen] == b"plugin_signature":
            skip = True
    if not skip:
        clean.extend(raw[start:end])
    pos = end

with tempfile.TemporaryDirectory() as td:
    pub_der = os.path.join(td, "pub.der")
    msg = os.path.join(td, "msg.bin")
    sig = os.path.join(td, "sig.bin")
    open(msg, "wb").write(clean)
    subprocess.check_call(["openssl", "pkey", "-in", key_file, "-pubout", "-outform", "DER", "-out", pub_der], stderr=subprocess.DEVNULL)
    subprocess.check_call(["openssl", "pkeyutl", "-sign", "-inkey", key_file, "-rawin", "-in", msg, "-out", sig])
    pub_raw = open(pub_der, "rb").read()[-32:]
    sig_raw = open(sig, "rb").read()

sig_json = json.dumps({
    "algorithm": "Ed25519",
    "publicKeyBase64": base64.b64encode(pub_raw).decode(),
    "signatureBase64": base64.b64encode(sig_raw).decode(),
}).encode()

name = b"plugin_signature"
body = varuint(len(name)) + name + sig_json
section = b"\x00" + varuint(len(body)) + body
open(out_path, "wb").write(bytes(clean) + section)
print(f"✅ Signed {out_path} (key: {base64.b64encode(pub_raw).decode()[:16]}...)")
PY
    '';

    wasm-install.exec = ''
      set -euo pipefail
      if [ $# -lt 1 ]; then
        echo "Usage: wasm-install <input.wasm>"
        exit 1
      fi
      INPUT="$1"
      PLUGINS_DIR="''${XDG_DATA_HOME:-$HOME/.local/share}/twonote/global/plugins"
      mkdir -p "$PLUGINS_DIR"
      TARGET="$PLUGINS_DIR/$(basename "$INPUT")"
      wasm-sign "$INPUT" "$TARGET"
      echo "📦 Installed signed plugin to $TARGET"
    '';

    test-all.exec = ''
      set -euo pipefail
      echo "🧪 Running full test suite..."
      test-rust
      test-wasm-sdk
      test-unit
      echo "✅ All tests passed!"
    '';

    # ─── CI Pipeline Checks Parity ───────────────────────────────────────────
    ci-check.exec = ''
      set -euo pipefail
      echo "🔍 [1/4] Running Rust CRDT tests and linter..."
      cargo test --manifest-path rust/Cargo.toml
      cargo clippy --manifest-path rust/Cargo.toml --all-targets -- -D warnings
      echo "🧪 [2/4] Running Kotlin JVM unit tests..."
      ./gradlew jvmTest --console=plain
      echo "🏗️ [3/4] Building Server target..."
      ./gradlew :server:build -x test --console=plain
      echo "🏗️ [3/4] Building WebAssembly target..."
      ./gradlew :composeApp:wasmJsBrowserDistribution --console=plain
      echo "🏗️ [3/4] Building JavaScript target..."
      ./gradlew :composeApp:jsBrowserDistribution --console=plain
      echo "📖 [4/4] Generating Dokka documentation..."
      ./gradlew dokkaGenerate --no-daemon
      echo "✅ All CI checks passed locally!"
    '';

    # ─── Documentation ───────────────────────────────────────────────────────
    doc-generate.exec = ''
      set -euo pipefail
      echo "📖 Generating Dokka documentation..."
      ./gradlew dokkaGenerate --no-daemon
      echo "✅ Documentation generated in build/dokka/html/"
    '';

    doc-open.exec = ''
      set -euo pipefail
      doc-generate
      INDEX_FILE="build/dokka/html/index.html"
      if [ -f "$INDEX_FILE" ]; then
        echo "🌐 Opening documentation in browser ($INDEX_FILE)..."
        xdg-open "$INDEX_FILE" 2>/dev/null || open "$INDEX_FILE" 2>/dev/null || echo "Open $INDEX_FILE in your browser"
      fi
    '';

    # ─── Podman Dev Services ─────────────────────────────────────────────────
    services-up.exec = ''
      set -euo pipefail
      echo "🦭 Starting local dev services (Postgres, Garage S3, etc.)..."
      podman compose -f docker/compose.yml up -d
    '';

    services-down.exec = ''
      set -euo pipefail
      echo "🛑 Stopping local dev services..."
      podman compose -f docker/compose.yml down
    '';
  };

  # Git Hooks for Push-Rules & CI Quality Gates
  git-hooks.hooks = {
    # Enforce Push Rule: Prevent pushing secret files
    check-secrets = {
      enable = true;
      name = "check-secrets (push-rules)";
      entry = toString (pkgs.writeShellScript "check-secrets" ''
        for file in "$@"; do
          if echo "$file" | grep -Ei '(\.pem$|\.key$|\.env(\..+)?$|\.secrets?($|/))' > /dev/null; then
            # Allow .env.example
            if echo "$file" | grep -Ei '\.env\.example$' > /dev/null; then
              continue
            fi
            echo "❌ Push-Regel verletzt: Geheimnis-Datei darf nicht committet werden: $file"
            exit 1
          fi
        done
      '');
      language = "system";
    };

    # Enforce Push Rule: Conventional Commits & reject WIP commit messages
    commit-msg-rules = {
      enable = true;
      name = "conventional-commits-and-wip-check";
      entry = toString (pkgs.writeShellScript "check-commit-msg" ''
        MSG_FILE="$1"
        MSG=$(head -n 1 "$MSG_FILE")

        # Reject WIP markers
        if echo "$MSG" | grep -Ei '(WIP|work in progress|temp|tmp|do not merge)' > /dev/null; then
          echo "❌ Push-Regel verletzt: Commit-Nachricht enthält verbotenen Begriff (WIP/work in progress/temp/tmp/do not merge):"
          echo "   \"$MSG\""
          exit 1
        fi

        # Enforce Conventional Commits pattern
        REGEX='^(feat|fix|docs|style|test|chore|ci|revert)(\([a-zA-Z0-9_.-]+\))?!?: .+'
        if ! echo "$MSG" | grep -Eq "$REGEX"; then
          echo "❌ Push-Regel verletzt: Commit-Nachricht muss Conventional Commits entsprechen:"
          echo "   Format: <type>(<scope>): <subject> oder <type>: <subject>"
          echo "   Erlaubte Typen: feat, fix, docs, style, test, chore, ci, revert"
          echo "   Aktuell: \"$MSG\""
          exit 1
        fi
      '');
      stages = [ "commit-msg" ];
      language = "system";
    };

    rust-fmt = {
      enable = true;
      name = "cargo fmt (rust)";
      entry = "cargo fmt --manifest-path rust/Cargo.toml --check";
      files = "^rust/.*\\.rs$";
      pass_filenames = false;
      language = "system";
    };

    rust-clippy = {
      enable = true;
      name = "cargo clippy (rust)";
      entry = "cargo clippy --manifest-path rust/Cargo.toml --all-targets -- -D warnings";
      files = "^rust/.*";
      pass_filenames = false;
      language = "system";
    };

    rust-test = {
      enable = true;
      name = "cargo test (rust)";
      entry = "cargo test --manifest-path rust/Cargo.toml";
      files = "^rust/.*";
      pass_filenames = false;
      language = "system";
    };
  };

  # Configure local.properties if needed when entering shell
  enterShell = ''
    # Ensure gradlew has executable permissions
    chmod +x ./gradlew 2>/dev/null || true

    # Nix store paths change when the SDK composition changes.
    if [ -n "$ANDROID_HOME" ]; then
      {
        echo "# This file was automatically generated by devenv."
        echo "sdk.dir=$ANDROID_HOME"
        if [ -n "$ANDROID_NDK_ROOT" ]; then
          echo "ndk.dir=$ANDROID_NDK_ROOT"
        elif [ -d "$ANDROID_HOME/ndk-bundle" ]; then
          echo "ndk.dir=$ANDROID_HOME/ndk-bundle"
        fi
      } > local.properties.tmp.$$
      mv local.properties.tmp.$$ local.properties
    elif [ ! -f "local.properties" ]; then
      # Create placeholder NDK directory to satisfy Gobley when building JVM/desktop targets
      mkdir -p .gradle/dummy-ndk
      echo "ndk.dir=$PWD/.gradle/dummy-ndk" > local.properties
    fi

    echo "📝 Welcome to the TwoNote development environment!"
    echo "📋 Available commands:"
    echo "   build-desktop  - Package desktop application for current OS"
    echo "   build-server   - Build backend server JAR"
    echo "   build-web-js   - Build production Web JS bundle"
    echo "   build-web-wasm - Build production Web Wasm bundle"
    echo "   build-android       - Assemble debug Android APK"
    echo "   build-all           - Build all platform targets sequentially"
    echo "   build-oci-server    - Build server OCI container tarball (Nix)"
    echo "   build-oci-frontend  - Build frontend OCI container tarball (Nix)"
    echo "   build-oci           - Build both server and frontend OCI tarballs"
    echo "   test-unit      - Run Kotlin multiplatform unit tests (jvmTest)"
    echo "   test-rust      - Run Rust CRDT unit tests"
    echo "   test-wasm-sdk  - Build & test Rust wasm-sdk"
    echo "   wasm-sign      - Sign a .wasm plugin with persistent dev Ed25519 key"
    echo "   wasm-install   - Sign and install a .wasm plugin into local global/plugins/"
    echo "   test-all       - Run both Kotlin and Rust test suites"
    echo "   ci-check       - Run all CI checks locally (Rust, tests, builds, Dokka)"
    echo "   doc-generate   - Generate Dokka HTML documentation"
    echo "   doc-open       - Generate and open Dokka documentation in browser"
    echo "   run-desktop    - Run Compose desktop app locally"
    echo "   run-server     - Run backend server locally"
    echo "   run-web-wasm   - Run Web Wasm in dev mode with live reload"
    echo "   run-web-js     - Run Web JS in dev mode with live reload"
    echo "   run-android    - Install Android app and reverse nginx (8090) and OIDC (9400) ports"
    echo "   services-up         - Start Podman dev services (compose.yml)"
    echo "   services-down       - Stop Podman dev services"
  '';
}
