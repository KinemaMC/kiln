# Provenance & Licensing Boundaries

## Upstream Dependencies

- Format decoding & host-neutral model representation (`dev.spm.core:*`): consumed from [`AIH-Interactive/spm-core`](https://github.com/AIH-Interactive/spm-core) at pinned release `1.4.13` (artifact commit `008617bb09bf20fd6f1a9fe046de8fa8cf4d552d`).
- External runtime libraries resolved transitively: `com.google.code.gson:gson`, `io.airlift:aircompressor`.
- Test framework: `org.junit.jupiter:junit-jupiter`.
- WebUI server: JDK standard library `com.sun.net.httpserver.HttpServer` (zero extra web dependencies).

## Bundled Third-Party Component (Independently Updatable)

- **`ysm-utils.js` (Blockbench YSM plugin)** from [`YesSteveModel/YSM-Utils-Plugins`](https://github.com/YesSteveModel/YSM-Utils-Plugins)
  - License: **MIT License** (`Copyright (c) 2020 tartaric_acid`) — full license text bundled at `src/main/resources/plugins/ysm-utils/LICENSE`.
  - Bundled baseline: release `v2.5.2` (SHA-256 recorded in `src/main/resources/plugins/ysm-utils/manifest.json`).
  - Independent updates: `kiln plugin update` (and the WebUI plugin card) download newer/pinned releases into the user's plugin override directory (`$KILN_HOME/plugins/ysm-utils`, `%APPDATA%/kiln/plugins/ysm-utils`, or `~/.local/share/kiln/plugins/ysm-utils`) so plugin updates do **not** require updating Kiln itself.

## Excluded Content

- **OpenYSM / YSMParser**: Not linked, copied, or used as a source or test oracle.
- **Third-party community models**: Never committed to this repository.
