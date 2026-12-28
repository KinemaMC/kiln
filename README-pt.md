<div align="center">

# Kiln

**Ferramenta independente de descompactação, restauração e conversão de modelos para o ecossistema KinemaMC, com CLI nativa para agentes e WebUI local para humanos.**

[![KinemaMC](https://img.shields.io/badge/KinemaMC-Ecosystem-3b82f6?style=flat-square)](https://github.com/KinemaMC)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-ea580c?style=flat-square)](#início-rápido)
[![Interfaces](https://img.shields.io/badge/Interface-CLI%20%7C%20WebUI-2ea44f?style=flat-square)](#uso)

<p>
  <a href="README.md">English</a> ·
  <a href="README-zh.md">简体中文</a> ·
  <a href="README-ja.md">日本語</a> ·
  <a href="README-es.md">Español</a> ·
  <a href="README-ko.md">한국어</a> ·
  <a href="README-ru.md">Русский</a> ·
  <a href="README-fr.md">Français</a> ·
  <strong>Português</strong>
</p>

</div>

---

## Visão Geral

**Kiln** descompacta, inspeciona, restaura e converte modelos 3D sem depender do runtime do Minecraft, direcionando cada formato ao editor ideal para sua geometria:

| Formato de origem | YSM sem criptografia (`.zip` / pasta) | Blockbench (`.bbmodel`) | Blender (`.blend`) | Direção |
|---|---|---|---|---|
| `.ysm` (v1 / v2) | Descriptografia sem perdas | Projeto convertido | — | Bidirecional (`.bbmodel` → YSM sem criptografia) |
| `.ysm` (v3 envelope) | Restauração e empacotamento | Reconstrução AABB/OBB | — | Bidirecional (saída sem criptografia) |
| `.mxc` (`<BOM>YSGP2`, 3.0) | Geometria + animações + áudio/PBR/GUI/idioma | Reconstrução AABB/OBB + animações | — | **Unidirecional** (sem `.bbmodel` → `.mxc`) |
| `.bbmodel` | Exportar YSM sem criptografia (dobra ossos aux.) | Direto | — | Apenas estrutura pública aberta |
| Bedrock (`geo.json`) | Empacotado como YSM aberto | Conversão sem perdas | — | Formato aberto |
| CPM / Figura | Suportado | Alvo principal | — | Ideal para Blockbench |
| glTF / GLB | — | — | Alvo principal (`scene.glb` + `build_scene.py` + `.blend`) | Ideal para Blender |

## Plugin oficial do Blockbench (MIT integrado, atualização independente)

O Kiln inclui `ysm-utils.js` (`v2.5.2`) de [`YesSteveModel/YSM-Utils-Plugins`](https://github.com/YesSteveModel/YSM-Utils-Plugins) sob licença **MIT** (`Copyright (c) 2020 tartaric_acid`). Atualize o plugin separadamente via `kiln plugin update` ou pela WebUI sem atualizar o Kiln.

## Uso

```text
kiln unpack  -i <entrada|diretório> -o <saída> [--to ysm-zip|ysm-dir|bbmodel|bedrock|blender] [--no-restore] [-j <threads>] [--json]
kiln export  -i <bbmodel> -o <saída> --to ysm-zip|ysm-dir [--json]
kiln info    -i <arquivo> [--json]
kiln list    -i <diretório> [--no-recursive] [--json]
kiln plugin  status|check|update [--tag <tag>]|export -o <caminho>|reset [--json]
kiln serve   [--host 127.0.0.1] [--port 7890] [--open]
kiln --version
```

- Todo item que não puder ser restaurado sem perdas é registrado em `_kiln/report.json`.

## Início Rápido

Requer **Java 17+**:

```bash
./gradlew build
```

Consulte [PROVENANCE.md](PROVENANCE.md) para detalhes de origem.
