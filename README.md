<div align="center">

# Kiln

**A standalone model unpacking, restoration, and format conversion tool for the KinemaMC ecosystem — with a native CLI for agents and an 8-language local WebUI for humans.**

[![KinemaMC](https://img.shields.io/badge/KinemaMC-Ecosystem-201d1d?style=flat-square)](https://github.com/KinemaMC)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-44403c?style=flat-square)](#quick-start)
[![Interfaces](https://img.shields.io/badge/Interface-CLI%20%7C%20WebUI-15803d?style=flat-square)](#usage)

<p>
  <strong>English</strong> ·
  <a href="README-zh.md">简体中文</a> ·
  <a href="README-ja.md">日本語</a> ·
  <a href="README-es.md">Español</a> ·
  <a href="README-ko.md">한국어</a> ·
  <a href="README-ru.md">Русский</a> ·
  <a href="README-fr.md">Français</a> ·
  <a href="README-pt.md">Português</a>
</p>

</div>

---

## Overview

**Kiln** unpacks, inspects, restores, and converts 3D character models across community formats without coupling to a Minecraft runtime or game loader. It routes each format to the target editor that fits its geometry paradigm best:

| Source Format | Unencrypted YSM (`.zip` / folder) | Blockbench (`.bbmodel`) | Blender (`.blend` bundle) | Direction |
|---|---|---|---|---|
| `.ysm` (v1 / v2) | Lossless decrypt & repack | Converted project | — | Bidirectional (`.bbmodel` → unencrypted YSM) |
| `.ysm` (v3 envelope) | Geometry + animations + controllers + media | AABB/OBB restore + animations | — | Bidirectional (export target: unencrypted YSM) |
| `.mxc` (`<BOM>YSGP2`, 3.0) | Geometry + animations + controllers + sounds/PBR/GUI/lang | AABB/OBB restore + animations | — | **One-way** (no `.bbmodel` → `.mxc`) |
| `.bbmodel` | Export unencrypted YSM (cube helper bones folded) | Pass-through | — | Public unencrypted layout only |
| Bedrock (`geo.json`) | Wrapped as unencrypted YSM | Lossless convert | — | Open format |
| CPM (`.cpmmodel`/`.cpmproject`/`.zip`) | Supported | Primary target | — | Voxel/bone formats suit Blockbench |
| Figura (`.figura`/`.figura.zip`/`.nbt`) | Supported (excludes Lua) | Primary target (preserves Lua/audio) | — | Voxel/bone formats suit Blockbench |
| glTF / GLB (`.glb`/`.gltf`) | — | — | Primary target (`scene.glb` + `build_scene.py` + optional headless `.blend`) | Skinned meshes & PBR suit Blender |

> **Honest restoration note**: For compiled `.ysm` v3 and `.mxc` models, cube parameters are baked into vertices and faces during export. Kiln reads bone hierarchies, pivots, rest rotations, and texture dimensions directly, then reconstructs axis-aligned boxes (AABB), oriented boxes (OBB), flat planes, and face UVs (`≤ 1e-4` block error). Everything that cannot be restored losslessly (such as compiled `format=1` Semaweave script IR or fallback quads) is explicitly recorded in `_kiln/report.json`.

## Official Blockbench YSM Plugin (MIT Bundled, Independently Updatable)

Kiln bundles [`YesSteveModel/YSM-Utils-Plugins`](https://github.com/YesSteveModel/YSM-Utils-Plugins) (`ysm-utils.js`, baseline `v2.5.2`) under the **MIT License** (`Copyright (c) 2020 tartaric_acid`; full license text in `src/main/resources/plugins/ysm-utils/LICENSE`). Updates are decoupled from Kiln itself: run `kiln plugin update` (or use the WebUI button) to install a newer or pinned release into your OS-native user plugin directory (`$KILN_HOME`, Windows `%APPDATA%\kiln`, macOS `~/Library/Application Support/kiln`, Linux `$XDG_DATA_HOME/kiln` or `~/.local/share/kiln`).

## Usage

### CLI (for agents, scripts, and CI)

```text
kiln unpack  -i <file|dir> -o <out> [--to ysm-zip|ysm-dir|bbmodel|bedrock|blender] [--no-restore] [-j <threads>] [--json]
kiln export  -i <bbmodel> -o <out> --to ysm-zip|ysm-dir [--json]
kiln info    -i <file> [--json]
kiln list    -i <directory> [--no-recursive] [--json]
kiln plugin  status|check|update [--tag <tag>]|export -o <path>|reset [--json]
kiln serve   [--host 127.0.0.1] [--port 7890] [--open]
kiln --version
```

- Pass `--json` for machine-readable output on `stdout` (diagnostics go to `stderr`).
- Directory `unpack` scans recursively and processes files concurrently (`-j`, default `min(cores, 8)`), writing `_kiln/batch-report.json`.
- Every single-file unpack/export writes `_kiln/report.json` with source metadata, restoration stats, and skipped items.

### WebUI (for humans)

```text
kiln serve --open
```

Opens a local browser interface bound to `127.0.0.1` following [DESIGN.md](DESIGN.md): flat hairline layout, Light/Dark themes, **8 languages** (`en`, `zh`, `ja`, `es`, `ko`, `ru`, `fr`, `pt`), variant metrics table, collapsible raw JSON, download links, and `ysm-utils` independent update controls.

## Packaging & Platforms (no Snap)

Release artifacts target **Windows**, **macOS**, and **Linux** without Snap:
- **Direct downloads**: `kiln-<ver>-all.jar`, `kiln-<ver>.tar.gz`, `kiln-<ver>.zip` (with `scripts/kiln` and `scripts/kiln.bat`)
- **Debian / Ubuntu family**: `kiln_<ver>_all.deb` (`packaging/debian/build-deb.sh`)
- **Fedora / RHEL family**: `kiln-<ver>-1.noarch.rpm` (`packaging/fedora/kiln.spec`)
- **Arch Linux**: `PKGBUILD` + `.SRCINFO` (`packaging/arch/`)

## Quick Start

Requires **Java 17+**. Build from source:

```bash
./gradlew build
```

## Provenance & Principles

- Built on clean-room format infrastructure from [`AIH-Interactive/spm-core`](https://github.com/AIH-Interactive/spm-core) (`1.4.14`) — see [PROVENANCE.md](PROVENANCE.md).
- Does **not** use or redistribute `OpenYSM` code or proprietary `Semaweave` jars.
- Bundles MIT-licensed `ysm-utils.js` with full copyright notice and independent update support (`kiln plugin update`).
- Every lossy step, fallback quad, or unsupported chunk is reported explicitly in `_kiln/report.json`.
