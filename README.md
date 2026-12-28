<div align="center">

# Kiln

**A standalone model unpacking, restoration, and format conversion tool for the KinemaMC ecosystem — with a native CLI for agents and a local WebUI for humans.**

[![KinemaMC](https://img.shields.io/badge/KinemaMC-Ecosystem-3b82f6?style=flat-square)](https://github.com/KinemaMC)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-ea580c?style=flat-square)](#quick-start)
[![Interfaces](https://img.shields.io/badge/Interface-CLI%20%7C%20WebUI-2ea44f?style=flat-square)](#usage)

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

| Source Format | Unencrypted YSM (`.zip` / folder) | Blockbench (`.bbmodel`) | Blender (`.blend`) | Direction |
|---|---|---|---|---|
| `.ysm` (v1 / v2) | Lossless decrypt & repack | Converted project | — | Bidirectional (`.bbmodel` → unencrypted YSM) |
| `.ysm` (v3 envelope) | Restored & repacked | AABB/OBB geometry restore | — | Bidirectional (export target: unencrypted YSM) |
| `.mxc` (YSGP2, 3.0) | Restored & repacked | AABB/OBB geometry restore | — | **One-way** (no `.bbmodel` → `.mxc`) |
| `.bbmodel` | Export unencrypted YSM | Pass-through | — | Public unencrypted layout only |
| Bedrock (`geo.json`) | Wrapped as unencrypted YSM | Lossless convert | — | Open format |
| CPM / Figura | — | Primary target *(Phase 2)* | — | Voxel/bone formats suit Blockbench |
| glTF / GLB | — | — | Primary target *(Phase 3)* | Skinned meshes & PBR suit Blender |

> **Honest restoration note**: For compiled `.ysm` v3 and `.mxc` models, cube parameters are baked into vertices and faces during export. Kiln reads bone hierarchies, pivots, rest rotations, and texture dimensions directly, then reconstructs axis-aligned boxes (AABB), oriented boxes (OBB), and face UVs. Visual appearance matches within `≤ 1e-4` block units, though numeric parameters may differ from the original author project. Everything that cannot be restored losslessly (such as compiled `format=1` script IR or fallback quads) is explicitly recorded in `_kiln/report.json`.

## Official Blockbench YSM Plugin (MIT Bundled, Independently Updatable)

Kiln bundles [`YesSteveModel/YSM-Utils-Plugins`](https://github.com/YesSteveModel/YSM-Utils-Plugins) (`ysm-utils.js`, baseline `v2.5.2`) under the **MIT License** (`Copyright (c) 2020 tartaric_acid`; full license text in `src/main/resources/plugins/ysm-utils/LICENSE`). Plugin updates are decoupled from Kiln itself: run `kiln plugin update` (or use the WebUI button) to install a newer or pinned release into your user plugin directory without upgrading Kiln.

## Usage

Kiln ships with two native interfaces over the same core service layer:

### CLI (for agents, scripts, and CI)

```text
kiln unpack  -i <input> -o <output> [--to ysm-zip|ysm-dir|bbmodel|bedrock] [--no-restore] [--json] [-j <threads>]
kiln export  -i <bbmodel> -o <output> --to ysm-zip|ysm-dir [--json]
kiln info    -i <file> [--json]
kiln list    -i <directory> [--json]
kiln plugin  status|check|update [--tag <tag>]|export -o <path>|reset [--json]
kiln serve   [--host 127.0.0.1] [--port 7890] [--open]
kiln --version
```

- Pass `--json` for machine-readable output on `stdout` (diagnostics go to `stderr`).
- No interactive prompts, deterministic exit codes.
- Every unpack/export writes `_kiln/report.json` with source metadata, restoration stats, and skipped items.

### WebUI (for humans)

```text
kiln serve --open
```

Opens a local browser interface bound to `127.0.0.1` by default: inspect models, pick target format, view restoration diagnostics, download unencrypted YSM `.zip` or `.bbmodel` projects, and access official `ysm-utils` download links.

## Quick Start

Requires **Java 17+**. Build from source:

```bash
./gradlew build
```

## Provenance & Principles

- Built on clean-room format infrastructure from [`AIH-Interactive/spm-core`](https://github.com/AIH-Interactive/spm-core) — see [PROVENANCE.md](PROVENANCE.md).
- Does **not** use or redistribute `OpenYSM` code.
- Bundles MIT-licensed `ysm-utils.js` with full copyright notice and independent update support (`kiln plugin update`).
- Every lossy step, fallback quad, or unsupported chunk is reported explicitly in `_kiln/report.json`.
