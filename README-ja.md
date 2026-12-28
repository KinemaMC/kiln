<div align="center">

# Kiln

**KinemaMC エコシステム向けの独立したモデル展開・復元・形式変換ツール。エージェント向けのネイティブ CLI と人間向けのローカル WebUI を提供します。**

[![KinemaMC](https://img.shields.io/badge/KinemaMC-Ecosystem-3b82f6?style=flat-square)](https://github.com/KinemaMC)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-ea580c?style=flat-square)](#クイックスタート)
[![Interfaces](https://img.shields.io/badge/Interface-CLI%20%7C%20WebUI-2ea44f?style=flat-square)](#使い方)

<p>
  <a href="README.md">English</a> ·
  <a href="README-zh.md">简体中文</a> ·
  <strong>日本語</strong> ·
  <a href="README-es.md">Español</a> ·
  <a href="README-ko.md">한국어</a> ·
  <a href="README-ru.md">Русский</a> ·
  <a href="README-fr.md">Français</a> ·
  <a href="README-pt.md">Português</a>
</p>

</div>

---

## 概要

**Kiln** は、Minecraft ランタイムやローダーに依存せずに 3D キャラクターモデルを展開・検査・復元・変換するツールです。各形式のジオメトリ特性に合わせて最適なターゲットエディタへ振り分けます。

| 入力形式 | 非暗号化 YSM (`.zip` / フォルダ) | Blockbench (`.bbmodel`) | Blender (`.blend`) | 方向 |
|---|---|---|---|---|
| `.ysm` (v1 / v2) | 可逆復号・再パッケージ | 変換プロジェクト | — | 双方向 (`.bbmodel` → 非暗号化 YSM) |
| `.ysm` (v3 envelope) | 復元・再パッケージ | AABB/OBB 形状復元 | — | 双方向 (出力は非暗号化 YSM) |
| `.mxc` (`<BOM>YSGP2`, 3.0) | 形状 + アニメ + 音声/PBR/GUI/言語 | AABB/OBB 形状復元 + アニメ | — | **片方向** (`.bbmodel` → `.mxc` 非対応) |
| `.bbmodel` | 非暗号化 YSM 出力（補助ボーン統合） | パススルー | — | 公開非暗号化レイアウトのみ |
| Bedrock (`geo.json`) | 非暗号化 YSM 化 | 可逆変換 | — | 公開形式 |
| CPM / Figura | 対応 | メインターゲット | — | ボクセル/ボーン系は Blockbench 向け |
| glTF / GLB | — | — | メインターゲット (`scene.glb` + `build_scene.py` + 任意 `.blend`) | スキンメッシュ/PBR は Blender 向け |

> **復元精度について**: コンパイル済み `.ysm` v3 や `.mxc` ではキューブパラメータが頂点・面へベイクされています。Kiln はボーン階層・ピボット・初期回転・テクスチャサイズを直接読み込み、AABB / OBB および面 UV を復元します。可逆復元できない要素（`format=1` スクリプト IR やフォールバック面など）は `_kiln/report.json` に明記されます。

## 公式 Blockbench YSM プラグイン（MIT 同梱・個別更新対応）

Kiln は [`YesSteveModel/YSM-Utils-Plugins`](https://github.com/YesSteveModel/YSM-Utils-Plugins) の `ysm-utils.js`（ベースライン `v2.5.2`）を **MIT License**（`Copyright (c) 2020 tartaric_acid`）のもと同梱しています。`kiln plugin update` または WebUI から Kiln 本体とは独立して更新できます。

## 使い方

```text
kiln unpack  -i <入力|ディレクトリ> -o <出力> [--to ysm-zip|ysm-dir|bbmodel|bedrock|blender] [--no-restore] [-j <スレッド数>] [--json]
kiln export  -i <bbmodel> -o <出力> --to ysm-zip|ysm-dir [--json]
kiln info    -i <ファイル> [--json]
kiln list    -i <ディレクトリ> [--no-recursive] [--json]
kiln plugin  status|check|update [--tag <tag>]|export -o <パス>|reset [--json]
kiln serve   [--host 127.0.0.1] [--port 7890] [--open]
kiln --version
```

- CLI はエージェントや CI 向けに `--json` 構造化出力と確定的な終了コードを提供します。
- `kiln serve --open` で `127.0.0.1` 限定のローカル WebUI を起動できます。

## クイックスタート

**Java 17+** が必要です：

```bash
./gradlew build
```

## 出所と原則

- [`AIH-Interactive/spm-core`](https://github.com/AIH-Interactive/spm-core) のクリーンルーム実装を利用します（[PROVENANCE.md](PROVENANCE.md) 参照）。
- `OpenYSM` のコードは使用・同梱しません。MIT ライセンスの `ysm-utils.js` は著作権表示を保持して同梱し、個別更新に対応します。
