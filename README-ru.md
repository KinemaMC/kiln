<div align="center">

# Kiln

**Автономный инструмент распаковки, восстановления и конвертации моделей для экосистемы KinemaMC с нативным CLI для агентов и локальным WebUI для людей.**

[![KinemaMC](https://img.shields.io/badge/KinemaMC-Ecosystem-3b82f6?style=flat-square)](https://github.com/KinemaMC)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-ea580c?style=flat-square)](#быстрый-старт)
[![Interfaces](https://img.shields.io/badge/Interface-CLI%20%7C%20WebUI-2ea44f?style=flat-square)](#использование)

<p>
  <a href="README.md">English</a> ·
  <a href="README-zh.md">简体中文</a> ·
  <a href="README-ja.md">日本語</a> ·
  <a href="README-es.md">Español</a> ·
  <a href="README-ko.md">한국어</a> ·
  <strong>Русский</strong> ·
  <a href="README-fr.md">Français</a> ·
  <a href="README-pt.md">Português</a>
</p>

</div>

---

## Обзор

**Kiln** распаковывает, анализирует, восстанавливает и конвертирует 3D-модели персонажей независимо от среды выполнения Minecraft, направляя каждый формат в наиболее подходящий редактор:

| Исходный формат | Незашифрованный YSM (`.zip` / папка) | Blockbench (`.bbmodel`) | Blender (`.blend`) | Направление |
|---|---|---|---|---|
| `.ysm` (v1 / v2) | Расшифровка без потерь | Конвертированный проект | — | Двустороннее (`.bbmodel` → незашифрованный YSM) |
| `.ysm` (v3 envelope) | Восстановление и упаковка | Восстановление AABB/OBB | — | Двустороннее (экспорт без шифрования) |
| `.mxc` (`<BOM>YSGP2`, 3.0) | Геометрия + анимации + аудио/PBR/GUI/языки | Восстановление AABB/OBB + анимации | — | **Одностороннее** (без `.bbmodel` → `.mxc`) |
| `.bbmodel` | Экспорт незашифрованного YSM (свёртка костей) | Напрямую | — | Только открытая структура |
| Bedrock (`geo.json`) | Упаковка в незашифрованный YSM | Без потерь | — | Открытый формат |
| CPM / Figura | Поддерживается | Основная цель | — | Подходит для Blockbench |
| glTF / GLB | — | — | Основная цель (`scene.glb` + `build_scene.py` + `.blend`) | Подходит для Blender |

## Официальный плагин Blockbench (MIT, встроен с независимым обновлением)

Kiln включает `ysm-utils.js` (`v2.5.2`) из [`YesSteveModel/YSM-Utils-Plugins`](https://github.com/YesSteveModel/YSM-Utils-Plugins) по лицензии **MIT** (`Copyright (c) 2020 tartaric_acid`). Плагин обновляется отдельно командой `kiln plugin update` или через WebUI без обновления Kiln.

## Использование

```text
kiln unpack  -i <вход|каталог> -o <выход> [--to ysm-zip|ysm-dir|bbmodel|bedrock|blender] [--no-restore] [-j <потоки>] [--json]
kiln export  -i <bbmodel> -o <выход> --to ysm-zip|ysm-dir [--json]
kiln info    -i <файл> [--json]
kiln list    -i <каталог> [--no-recursive] [--json]
kiln plugin  status|check|update [--tag <tag>]|export -o <путь>|reset [--json]
kiln serve   [--host 127.0.0.1] [--port 7890] [--open]
kiln --version
```

- Всё, что невозможно восстановить без потерь, фиксируется в `_kiln/report.json`.

## Быстрый старт

Требуется **Java 17+**:

```bash
./gradlew build
```

Подробнее о происхождении кода см. в [PROVENANCE.md](PROVENANCE.md).
