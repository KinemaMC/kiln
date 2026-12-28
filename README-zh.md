<div align="center">

# Kiln

**面向 KinemaMC 生态的独立模型解包、还原与格式转换工具——原生提供面向 Agent 的 CLI 与 8 语言本地 WebUI。**

[![KinemaMC](https://img.shields.io/badge/KinemaMC-Ecosystem-201d1d?style=flat-square)](https://github.com/KinemaMC)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-44403c?style=flat-square)](#快速开始)
[![Interfaces](https://img.shields.io/badge/Interface-CLI%20%7C%20WebUI-15803d?style=flat-square)](#使用方式)

<p>
  <a href="README.md">English</a> ·
  <strong>简体中文</strong> ·
  <a href="README-ja.md">日本語</a> ·
  <a href="README-es.md">Español</a> ·
  <a href="README-ko.md">한국어</a> ·
  <a href="README-ru.md">Русский</a> ·
  <a href="README-fr.md">Français</a> ·
  <a href="README-pt.md">Português</a>
</p>

</div>

---

## 简介

**Kiln** 是独立于 Minecraft 运行时与加载器的模型解包、检视、还原与互转工具，按模型本身的几何范式路由到最合适的目标编辑器：

| 源格式 | 未加密 YSM（`.zip` / 目录） | Blockbench（`.bbmodel`） | Blender（`.blend` 工程包） | 方向说明 |
|---|---|---|---|---|
| `.ysm`（v1 / v2） | 无损解密并重打包 | 转换导出 | — | 双向（`.bbmodel` → 未加密 YSM） |
| `.ysm`（v3 envelope） | 几何 + 动画 + controller + 媒体 | AABB/OBB 反推 + 动画 | — | 双向（导出侧为未加密 YSM） |
| `.mxc`（`<BOM>YSGP2`，3.0） | 几何 + 动画 + controller + 音效/PBR/GUI/语言 | AABB/OBB 反推 + 动画 | — | **单向**（不做 `.bbmodel` → `.mxc`） |
| `.bbmodel` | 导出未加密 YSM（自动折叠辅助骨骼） | 原样透传 | — | 仅产出公开未加密布局 |
| Bedrock（`geo.json`） | 封装为未加密 YSM | 无损转换 | — | 开放格式 |
| CPM（`.cpmmodel`/`.cpmproject`/`.zip`） | 支持 | 主力目标 | — | 方块骨骼系契合 Blockbench |
| Figura（`.figura`/`.figura.zip`/`.nbt`） | 支持（不含 Lua） | 主力目标（保留 Lua/音频） | — | 方块骨骼系契合 Blockbench |
| glTF / GLB（`.glb`/`.gltf`） | — | — | 主力目标（`scene.glb` + `build_scene.py` + 可选无头 `.blend`） | 自由网格与 PBR 契合 Blender |

> **关于几何还原的诚实说明**：编译后的 `.ysm` v3 与 `.mxc` 会将方块参数烘焙为底层顶点和面。Kiln 直接读取骨骼层级、`pivot`、初始旋转与贴图尺寸，再反推出 AABB、OBB、平面与面 UV（最大误差 `≤ 1e-4` 方块单位）。所有无法无损还原的内容（例如已编译的 `format=1` Semaweave 脚本 IR 或降级四边形）都会明确写入 `_kiln/report.json`。

## Blockbench 官方 YSM 插件（MIT 内置，支持独立更新）

Kiln 内置 [`YesSteveModel/YSM-Utils-Plugins`](https://github.com/YesSteveModel/YSM-Utils-Plugins) 的 `ysm-utils.js`（基线 `v2.5.2`，**MIT License**，`Copyright (c) 2020 tartaric_acid`）。插件更新与 Kiln 解耦：运行 `kiln plugin update` 或在 WebUI 点击更新即可写入系统原生覆盖目录（`$KILN_HOME`、Windows `%APPDATA%\kiln`、macOS `~/Library/Application Support/kiln`、Linux `$XDG_DATA_HOME/kiln` 或 `~/.local/share/kiln`），无需升级 Kiln。

## 使用方式

### CLI（面向 Agent、脚本与 CI）

```text
kiln unpack  -i <文件|目录> -o <输出> [--to ysm-zip|ysm-dir|bbmodel|bedrock|blender] [--no-restore] [-j <线程>] [--json]
kiln export  -i <bbmodel> -o <输出> --to ysm-zip|ysm-dir [--json]
kiln info    -i <文件> [--json]
kiln list    -i <目录> [--no-recursive] [--json]
kiln plugin  status|check|update [--tag <tag>]|export -o <路径>|reset [--json]
kiln serve   [--host 127.0.0.1] [--port 7890] [--open]
kiln --version
```

- 传入 `--json` 在 `stdout` 输出结构化 JSON（日志走 `stderr`）；
- `unpack` 传入目录时递归扫描并支持 `-j` 并发处理（默认 `min(核心数, 8)`），输出 `_kiln/batch-report.json`；
- 单文件解包/导出均生成 `_kiln/report.json`。

### WebUI（面向人）

```text
kiln serve --open
```

默认仅绑定 `127.0.0.1` 的本地界面，遵循 [DESIGN.md](DESIGN.md)（细线扁平布局、浅色/深色双主题、无渐变/无发光），内置 **8 种语言**切换（`en`/`zh`/`ja`/`es`/`ko`/`ru`/`fr`/`pt`）、几何变体明细表、可折叠原始 JSON、产物下载与 `ysm-utils` 独立更新控制。

## 打包与平台（无 Snap）

面向 **Windows**、**macOS** 与 **Linux**（不提供 Snap）：
- **直下包**：`kiln-<ver>-all.jar`、`kiln-<ver>.tar.gz`、`kiln-<ver>.zip`（含 `scripts/kiln` 与 `scripts/kiln.bat`）
- **Debian / Ubuntu 系列**：`kiln_<ver>_all.deb`（`packaging/debian/build-deb.sh`）
- **Fedora / RHEL 系列**：`kiln-<ver>-1.noarch.rpm`（`packaging/fedora/kiln.spec`）
- **Arch Linux**：`PKGBUILD` + `.SRCINFO`（`packaging/arch/`）

## 快速开始

需要 **Java 17+**，从源码构建：

```bash
./gradlew build
```

## 来源与原则

- 底层格式解析复用 [`AIH-Interactive/spm-core`](https://github.com/AIH-Interactive/spm-core)（`1.4.14`）的干净实现——详见 [PROVENANCE.md](PROVENANCE.md)。
- **不**使用 `OpenYSM` 代码或闭源 `Semaweave` jar。
- 按 MIT 许可内置 `ysm-utils.js`，保留原版权声明并支持独立更新。
- 任何有损步骤、降级四边形或未支持 chunk 均在 `_kiln/report.json` 明确记录。
