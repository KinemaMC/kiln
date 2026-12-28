<div align="center">

# Kiln

**面向 KinemaMC 生态的独立模型解包、还原与格式转换工具——原生提供面向 Agent 的 CLI 与面向人类的本地 WebUI。**

[![KinemaMC](https://img.shields.io/badge/KinemaMC-Ecosystem-3b82f6?style=flat-square)](https://github.com/KinemaMC)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-ea580c?style=flat-square)](#快速开始)
[![Interfaces](https://img.shields.io/badge/Interface-CLI%20%7C%20WebUI-2ea44f?style=flat-square)](#使用方式)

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

**Kiln** 是独立于 Minecraft 运行时与加载器的模型解包、检视、还原与互转工具，并按模型本身的几何范式路由到最合适的目标编辑器：

| 源格式 | 未加密 YSM（`.zip` / 目录） | Blockbench（`.bbmodel`） | Blender（`.blend`） | 方向说明 |
|---|---|---|---|---|
| `.ysm`（v1 / v2） | 无损解密并重打包 | 转换导出 | — | 双向（`.bbmodel` 可导回未加密 YSM） |
| `.ysm`（v3 envelope） | 还原后重打包 | AABB / OBB 几何反推 | — | 双向（导出侧为未加密 YSM） |
| `.mxc`（YSGP2，3.0） | 还原后重打包 | AABB / OBB 几何反推 | — | **单向**（不做 `.bbmodel` → `.mxc`） |
| `.bbmodel` | 导出未加密 YSM | 原样透传 | — | 仅产出公开未加密布局 |
| Bedrock（`geo.json`） | 封装为未加密 YSM | 无损转换 | — | 开放格式 |
| CPM / Figura | — | 主力目标 *（Phase 2）* | — | 方块骨骼系契合 Blockbench |
| glTF / GLB | — | — | 主力目标 *（Phase 3）* | 自由网格与 PBR 契合 Blender |

> **关于几何还原的诚实说明**：编译后的 `.ysm` v3 与 `.mxc` 会将方块参数烘焙为底层顶点和面。Kiln 会直接读取骨骼层级、`pivot`、初始旋转与贴图尺寸，再反推出轴对齐盒（AABB）、带旋转盒（OBB）和各面 UV。视觉误差通常在 `≤ 1e-4` 方块单位内，但具体参数数值可能与原作者工程略有不同。所有无法无损还原的内容（例如已编译的 `format=1` 脚本 IR 或降级四边形）都会明确写入 `_kiln/report.json`。

## Blockbench 官方 YSM 插件（MIT 内置，支持独立更新）

Kiln 内置 [`YesSteveModel/YSM-Utils-Plugins`](https://github.com/YesSteveModel/YSM-Utils-Plugins) 的 `ysm-utils.js`（基线 `v2.5.2`，**MIT License**，完整保留 `Copyright (c) 2020 tartaric_acid` 与许可文本）。插件与 Kiln 版本解耦：通过 `kiln plugin update` 或 WebUI 即可单独更新或指定版本，无需连同 Kiln 一起升级。

## 使用方式

Kiln 在同一套核心服务层之上原生提供两种入口：

### CLI（面向 Agent、脚本与 CI）

```text
kiln unpack  -i <输入> -o <输出> [--to ysm-zip|ysm-dir|bbmodel|bedrock] [--no-restore] [--json] [-j <线程>]
kiln export  -i <bbmodel> -o <输出> --to ysm-zip|ysm-dir [--json]
kiln info    -i <文件> [--json]
kiln list    -i <目录> [--json]
kiln plugin  status|check|update [--tag <tag>]|export -o <路径>|reset [--json]
kiln serve   [--host 127.0.0.1] [--port 7890] [--open]
kiln --version
```

- 传入 `--json` 即可在 `stdout` 输出结构化 JSON（日志走 `stderr`）；
- 全程无交互阻塞、退出码确定；
- 每次解包或导出均生成 `_kiln/report.json`，记录来源元数据、反推统计与跳过项。

### WebUI（面向人）

```text
kiln serve --open
```

默认仅绑定 `127.0.0.1` 的本地网页界面：拖拽或指定路径上传模型、选择输出格式、查看诊断报告、下载未加密 YSM `.zip` 或 `.bbmodel` 工程，并提供 `ysm-utils` 官方下载链接卡片。

## 快速开始

需要 **Java 17+**，从源码构建：

```bash
./gradlew build
```

## 来源与原则

- 底层格式解析复用 [`AIH-Interactive/spm-core`](https://github.com/AIH-Interactive/spm-core) 的干净实现——详见 [PROVENANCE.md](PROVENANCE.md)。
- **不**使用 `OpenYSM` 代码。
- 按 MIT 许可内置 `ysm-utils.js`，保留原版权声明并支持独立更新。
- 任何有损步骤、降级四边形或未支持 chunk 均在 `_kiln/report.json` 明确记录。
