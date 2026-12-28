<div align="center">

# Kiln

**KinemaMC 생태계를 위한 독립형 모델 언패킹·복원·포맷 변환 도구 — 에이전트용 네이티브 CLI와 사용자용 로컬 WebUI를 제공합니다.**

[![KinemaMC](https://img.shields.io/badge/KinemaMC-Ecosystem-3b82f6?style=flat-square)](https://github.com/KinemaMC)
[![Java 17+](https://img.shields.io/badge/Java-17%2B-ea580c?style=flat-square)](#빠른-시작)
[![Interfaces](https://img.shields.io/badge/Interface-CLI%20%7C%20WebUI-2ea44f?style=flat-square)](#사용법)

<p>
  <a href="README.md">English</a> ·
  <a href="README-zh.md">简体中文</a> ·
  <a href="README-ja.md">日本語</a> ·
  <a href="README-es.md">Español</a> ·
  <strong>한국어</strong> ·
  <a href="README-ru.md">Русский</a> ·
  <a href="README-fr.md">Français</a> ·
  <a href="README-pt.md">Português</a>
</p>

</div>

---

## 개요

**Kiln**은 Minecraft 런타임에 의존하지 않고 3D 캐릭터 모델을 언패킹·검사·복원·변환합니다. 각 포맷의 기하 구조에 맞는 최적의 편집기로 라우팅합니다.

| 원본 포맷 | 비암호화 YSM (`.zip` / 폴더) | Blockbench (`.bbmodel`) | Blender (`.blend`) | 방향 |
|---|---|---|---|---|
| `.ysm` (v1 / v2) | 무손실 복호화 및 재패키징 | 변환된 프로젝트 | — | 양방향 (`.bbmodel` → 비암호화 YSM) |
| `.ysm` (v3 envelope) | 복원 후 재패키징 | AABB/OBB 기하 복원 | — | 양방향 (출력은 비암호화 YSM) |
| `.mxc` (`<BOM>YSGP2`, 3.0) | 기하 + 애니메이션 + 오디오/PBR/GUI/언어 | AABB/OBB 복원 + 애니메이션 | — | **단방향** (`.bbmodel` → `.mxc` 미지원) |
| `.bbmodel` | 비암호화 YSM 내보내기(보조 본 병합) | 패스스루 | — | 공개 비암호화 구조만 생성 |
| Bedrock (`geo.json`) | 비암호화 YSM 패키징 | 무손실 변환 | — | 공개 포맷 |
| CPM / Figura | 지원 | 주요 대상 | — | Blockbench에 적합 |
| glTF / GLB | — | — | 주요 대상 (`scene.glb` + `build_scene.py` + 선택 `.blend`) | Blender에 적합 |

## 공식 Blockbench YSM 플러그인 (MIT 내장, 개별 업데이트 지원)

Kiln은 [`YesSteveModel/YSM-Utils-Plugins`](https://github.com/YesSteveModel/YSM-Utils-Plugins)의 `ysm-utils.js`(`v2.5.2`)를 **MIT License**(`Copyright (c) 2020 tartaric_acid`)로 내장합니다. `kiln plugin update` 또는 WebUI에서 Kiln을 업데이트하지 않고 플러그인만 별도로 업데이트할 수 있습니다.

## 사용법

```text
kiln unpack  -i <입력|디렉터리> -o <출력> [--to ysm-zip|ysm-dir|bbmodel|bedrock|blender] [--no-restore] [-j <스레드>] [--json]
kiln export  -i <bbmodel> -o <출력> --to ysm-zip|ysm-dir [--json]
kiln info    -i <파일> [--json]
kiln list    -i <디렉터리> [--no-recursive] [--json]
kiln plugin  status|check|update [--tag <tag>]|export -o <경로>|reset [--json]
kiln serve   [--host 127.0.0.1] [--port 7890] [--open]
kiln --version
```

- 무손실 복원이 불가능한 항목은 모두 `_kiln/report.json`에 기록됩니다.

## 빠른 시작

**Java 17+** 필요:

```bash
./gradlew build
```

출처 및 원칙은 [PROVENANCE.md](PROVENANCE.md)를 참고하세요.
