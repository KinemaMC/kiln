# Kiln WebUI Design Specification

Grounded in [VoltAgent/awesome-design-md](https://github.com/VoltAgent/awesome-design-md) (primarily the stark hairline-grid discipline of `opencode.ai` and `vercel`, adapted for a local desktop/browser conversion utility).

## Principles (Anti-AI-Slop Rules)

1. **No decorative gradients, glows, shadows, or glassmorphism.** Surfaces are flat solid planes separated only by `1px` hairlines.
2. **Stark, honest palette with Light & Dark modes.**
   - Light (default): canvas `#fdfcfc`, subtle surface `#f6f5f4`, ink `#201d1d`, muted `#646262`, hairline `rgba(15,0,0,0.12)`.
   - Dark: canvas `#0c0c0c`, subtle surface `#141414`, ink `#ededed`, muted `#8a8a8a`, hairline `rgba(255,255,255,0.12)`.
   - Functional accents only: primary action = ink/canvas inversion (`#201d1d` / `#fdfcfc`), success `#15803d` / `#4ade80`, error `#b91c1c` / `#f87171`.
3. **Disciplined geometry.** `4px` border radius for controls and panels; `0px` for inner table rows and rules. No oversized rounded-xl cards or pill spam.
4. **Typography.** Crisp system sans for prose/UI + monospace with `font-variant-numeric: tabular-nums` for file sizes, versions, hashes, paths, coverage percentages, error metrics, and raw JSON. CJK fallback stack included for `zh` / `ja` / `ko`.
5. **Data first.** Inspection and conversion render a compact, scannable variant metrics table (`Variant | Bones | Quads | AABB | OBB | Flat | Fallback | Coverage | Max Err`) above a collapsible raw JSON block.
6. **Full 8-language parity.** `en`, `zh`, `ja`, `es`, `ko`, `ru`, `fr`, `pt` with browser auto-detection and `localStorage` persistence.
