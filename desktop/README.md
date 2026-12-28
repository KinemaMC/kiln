# Kiln Desktop (GPUI POC)

Optional native Rust GPU-accelerated desktop shell for **Kiln**, powered by [GPUI](https://www.gpui.rs/).
Runs as a lightweight wrapper invoking the local `kiln-all.jar` sidecar (zero parser duplication, full 8-language switcher matching the WebUI).

## Prerequisites (no Snap)

- **Rust**: stable toolchain via `rustup`
- **Java**: 17+ (`JAVA_HOME` or `java` on `PATH`)
- **Windows**: Visual Studio Build Tools (MSVC C++ workload)
- **macOS**: Xcode Command Line Tools (`xcode-select --install`)
- **Debian / Ubuntu**:
  ```bash
  sudo apt-get install build-essential pkg-config libxkbcommon-dev libwayland-dev libvulkan-dev libxcb-xkb-dev libfontconfig1-dev libssl-dev
  ```
- **Fedora**:
  ```bash
  sudo dnf install gcc pkgconf-pkg-config libxkbcommon-devel wayland-devel vulkan-loader-devel libxcb-devel fontconfig-devel openssl-devel
  ```
- **Arch Linux**:
  ```bash
  sudo pacman -S base-devel pkgconf libxkbcommon wayland vulkan-icd-loader libxcb fontconfig openssl
  ```

## Build & Run

```bash
# 1. Build the Kiln fat JAR in the repo root
./gradlew build

# 2. Build and launch the GPUI shell (always use --release for smooth UI)
cd desktop
cargo run --release
```

Set `KILN_JAR=/path/to/kiln-all.jar` if the JAR is not adjacent to the executable or under `../build/libs/`.
