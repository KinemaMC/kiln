<div align="center">

# Kiln

**Outil autonome de décompression, restauration et conversion de modèles pour l'écosystème KinemaMC, avec une CLI native pour les agents et une WebUI locale pour les humains.**

[![KinemaMC](https://img.shields.io/badge/KinemaMC-Ecosystem-3b82f6?style=flat-square)](https://github.com/KinemaMC)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-ea580c?style=flat-square)](#démarrage-rapide)
[![Interfaces](https://img.shields.io/badge/Interface-CLI%20%7C%20WebUI-2ea44f?style=flat-square)](#utilisation)

<p>
  <a href="README.md">English</a> ·
  <a href="README-zh.md">简体中文</a> ·
  <a href="README-ja.md">日本語</a> ·
  <a href="README-es.md">Español</a> ·
  <a href="README-ko.md">한국어</a> ·
  <a href="README-ru.md">Русский</a> ·
  <strong>Français</strong> ·
  <a href="README-pt.md">Português</a>
</p>

</div>

---

## Aperçu

**Kiln** décompresse, inspecte, restaure et convertit des modèles 3D sans dépendre du moteur de jeu Minecraft, en orientant chaque format vers l'éditeur adapté à sa géométrie :

| Format source | YSM non chiffré (`.zip` / dossier) | Blockbench (`.bbmodel`) | Blender (`.blend`) | Direction |
|---|---|---|---|---|
| `.ysm` (v1 / v2) | Déchiffrement sans perte | Projet converti | — | Bidirectionnel (`.bbmodel` → YSM non chiffré) |
| `.ysm` (v3 envelope) | Restauration et empaquetage | Reconstruction AABB/OBB | — | Bidirectionnel (export non chiffré) |
| `.mxc` (`<BOM>YSGP2`, 3.0) | Géométrie + animations + audio/PBR/GUI/langues | Reconstruction AABB/OBB + animations | — | **Unidirectionnel** (pas de `.bbmodel` → `.mxc`) |
| `.bbmodel` | Export YSM non chiffré (fusion os auxiliaires) | Direct | — | Format public non chiffré uniquement |
| Bedrock (`geo.json`) | Empaqueté en YSM non chiffré | Conversion sans perte | — | Format ouvert |
| CPM / Figura | Pris en charge | Cible principale | — | Adapté à Blockbench |
| glTF / GLB | — | — | Cible principale (`scene.glb` + `build_scene.py` + `.blend`) | Adapté à Blender |

## Plugin officiel Blockbench (MIT intégré, mise à jour indépendante)

Kiln embarque `ysm-utils.js` (`v2.5.2`) de [`YesSteveModel/YSM-Utils-Plugins`](https://github.com/YesSteveModel/YSM-Utils-Plugins) sous licence **MIT** (`Copyright (c) 2020 tartaric_acid`). Il peut être mis à jour séparément via `kiln plugin update` ou la WebUI sans mettre à jour Kiln.

## Utilisation

```text
kiln unpack  -i <entrée|répertoire> -o <sortie> [--to ysm-zip|ysm-dir|bbmodel|bedrock|blender] [--no-restore] [-j <threads>] [--json]
kiln export  -i <bbmodel> -o <sortie> --to ysm-zip|ysm-dir [--json]
kiln info    -i <fichier> [--json]
kiln list    -i <répertoire> [--no-recursive] [--json]
kiln plugin  status|check|update [--tag <tag>]|export -o <chemin>|reset [--json]
kiln serve   [--host 127.0.0.1] [--port 7890] [--open]
kiln --version
```

- Tout élément non reconstructible sans perte est consigné dans `_kiln/report.json`.

## Démarrage rapide

Nécessite **Java 17+** :

```bash
./gradlew build
```

Voir [PROVENANCE.md](PROVENANCE.md) pour la traçabilité des sources.
