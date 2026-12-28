<div align="center">

# Kiln

**Herramienta independiente de desempaquetado, restauración y conversión de modelos para el ecosistema KinemaMC, con CLI nativa para agentes y WebUI local para personas.**

[![KinemaMC](https://img.shields.io/badge/KinemaMC-Ecosystem-3b82f6?style=flat-square)](https://github.com/KinemaMC)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-ea580c?style=flat-square)](#inicio-rápido)
[![Interfaces](https://img.shields.io/badge/Interface-CLI%20%7C%20WebUI-2ea44f?style=flat-square)](#uso)

<p>
  <a href="README.md">English</a> ·
  <a href="README-zh.md">简体中文</a> ·
  <a href="README-ja.md">日本語</a> ·
  <strong>Español</strong> ·
  <a href="README-ko.md">한국어</a> ·
  <a href="README-ru.md">Русский</a> ·
  <a href="README-fr.md">Français</a> ·
  <a href="README-pt.md">Português</a>
</p>

</div>

---

## Descripción

**Kiln** desempaqueta, inspecciona, restaura y convierte modelos 3D sin depender del tiempo de ejecución de Minecraft. Enruta cada formato al editor más adecuado según su geometría:

| Formato origen | YSM sin cifrar (`.zip` / carpeta) | Blockbench (`.bbmodel`) | Blender (`.blend`) | Dirección |
|---|---|---|---|---|
| `.ysm` (v1 / v2) | Descifrado y reempaquetado sin pérdida | Proyecto convertido | — | Bidireccional (`.bbmodel` → YSM sin cifrar) |
| `.ysm` (v3 envelope) | Restaurado y reempaquetado | Reconstrucción AABB/OBB | — | Bidireccional (salida sin cifrar) |
| `.mxc` (`<BOM>YSGP2`, 3.0) | Geometría + animaciones + audio/PBR/GUI/idioma | Reconstrucción AABB/OBB + animaciones | — | **Unidireccional** (sin `.bbmodel` → `.mxc`) |
| `.bbmodel` | Exportar YSM sin cifrar (pliega huesos auxiliares) | Directo | — | Solo estructura pública sin cifrar |
| Bedrock (`geo.json`) | Empaquetado como YSM sin cifrar | Conversión sin pérdida | — | Formato abierto |
| CPM / Figura | Soportado | Destino principal | — | Ideal para Blockbench |
| glTF / GLB | — | — | Destino principal (`scene.glb` + `build_scene.py` + `.blend` opcional) | Ideal para Blender |

## Plugin oficial de Blockbench (MIT integrado, actualizable por separado)

Kiln integra `ysm-utils.js` (`v2.5.2`) de [`YesSteveModel/YSM-Utils-Plugins`](https://github.com/YesSteveModel/YSM-Utils-Plugins) bajo licencia **MIT** (`Copyright (c) 2020 tartaric_acid`). Puede actualizarse de forma independiente mediante `kiln plugin update` o desde la WebUI sin actualizar Kiln.

## Uso

```text
kiln unpack  -i <entrada|directorio> -o <salida> [--to ysm-zip|ysm-dir|bbmodel|bedrock|blender] [--no-restore] [-j <hilos>] [--json]
kiln export  -i <bbmodel> -o <salida> --to ysm-zip|ysm-dir [--json]
kiln info    -i <archivo> [--json]
kiln list    -i <directorio> [--no-recursive] [--json]
kiln plugin  status|check|update [--tag <tag>]|export -o <ruta>|reset [--json]
kiln serve   [--host 127.0.0.1] [--port 7890] [--open]
kiln --version
```

- Todo elemento que no pueda restaurarse sin pérdida se documenta explícitamente en `_kiln/report.json`.

## Inicio rápido

Requiere **Java 17+**:

```bash
./gradlew build
```

Consulte [PROVENANCE.md](PROVENANCE.md) para los detalles de origen y licencia.
