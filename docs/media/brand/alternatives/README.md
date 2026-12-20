# Icon Alternatives — Palette & Reference

All designs: 1024×1024 viewBox, rounded tile (rx 232). No gradients, no glows, flat solid colors only. Stroke weights sized for 48px legibility.

---

## alt-1-paper-ink — Warm paper & ink

**Reference:** Claude/Anthropic (terracotta + cream), Notion (flat ink on paper)

| Role | Hex | Usage |
|------|-----|-------|
| Tile (paper) | `#F5EFE4` | Cream background |
| Mark (ink) | `#1C1A17` | Eye outline, iris arc, path stroke |
| Accent | `#D96B43` | Single terracotta dot at path end (pupil/waypoint) |

**Concept:** Single brush stroke — eye outline flows into the path (길). One accent dot marks the waypoint. Feels like ink on warm paper.

---

## alt-2-cobalt — Single bold cobalt

**Reference:** Things 3 (bold single-color mark), Toss (clean cobalt tile)

| Role | Hex | Usage |
|------|-----|-------|
| Tile | `#1E4BFF` | Cobalt blue |
| Mark (positive) | `#FFFFFF` | Bold rounded capsule eye |
| Mark (negative) | `#1E4BFF` | Inner capsule cutout (iris), trail cutout |
| Accent | `#FFFFFF` | Small dot at trail end |

**Concept:** White-on-cobalt monogram. Eye as rounded capsule; inner capsule is negative space. Trail is a rectangular cutout from the inner capsule. High contrast, reads at tiny sizes.

---

## alt-3-butter — Butter yellow playful

**Reference:** KakaoTalk / 당근마켓 / Duolingo (high-chroma single-color friendliness)

| Role | Hex | Usage |
|------|-----|-------|
| Tile | `#FFD84D` | Butter yellow |
| Mark | `#2B1B12` | Espresso — overlapping circles (figure-8 eye) + bridge |
| Accent | `#2B1B12` | Trail stroke + end dot |
| Highlight | `#FFFFFF` | Small glint on left circle |

**Concept:** Two overlapping rounded circles form a friendly eye shape. White glint adds playfulness. Trail curves organically from the right circle.

---

## alt-4-swiss — Swiss mono + one accent

**Reference:** Teenage Engineering / Braun / Swiss graphic design (grid, mono, one red dot)

| Role | Hex | Usage |
|------|-----|-------|
| Tile | `#F4F4F0` | Off-white |
| Mark | `#000000` | Two arcs (upper/lower lid) + centered iris circle + straight diagonal trail |
| Accent | `#E8342A` | Single red dot at trail end (pupil = waypoint) |

**Concept:** Geometric reduction. Eye = two arcs + circle. Trail = straight 45° line on the grid. Red dot is the only color — the pupil *is* the waypoint.

---

## Preview

`preview-sheet.png` — all 4 at 128px (top row) and 48px (bottom row) for quick legibility check.

---

## Cobalt Variants (based on alt-2-cobalt)

### alt-2b-deeper — Deeper calmer blue

**Change:** Tile color only — deeper cobalt `#1638C9` (vs original `#1E4BFF`). Mark identical.

### alt-2c-brighter — Brighter cheerful blue

**Change:** Tile color only — brighter cobalt `#2B5CFF`. Mark identical.

### alt-2d-dot-pupil — Dot pupil + short tail

**Change:** Inner mark — round dot pupil (r88) replaces capsule iris. Short rectangular tail cutout. Tile: original `#1E4BFF`.

### alt-2e-slimmer — Slimmer eye capsule, longer tail

**Change:** Eye capsule wider horizontally (190→834 vs 218→806), shorter vertically (460→564 vs 440→584). Inner capsule and tail proportionally adjusted. Tile: original `#1E4BFF`.

---

## Preview (Cobalt)

`preview-cobalt.png` — original alt-2-cobalt + 4 variants at 512px (top row) and 48px (bottom row) for side-by-side comparison.

---

## 2b Refinements (based on alt-2b-deeper)

**Selected:** `alt-2b2-rounder` is the final app icon, applied across the app and brand assets.

All keep the deep-blue tile `#1638C9` and the white capsule-eye monogram identity; only the mark changes. Flat solid colors only, no gradients or glows.

| Role | Hex | Usage |
|------|-----|-------|
| Tile | `#1638C9` | Deep calmer blue (same as alt-2b-deeper) |
| Mark (positive) | `#FFFFFF` | Bold rounded capsule eye / dot at trail end |
| Mark (negative) | `#1638C9` | Inner iris cutout, trail cutout |

### alt-2b1-bolder — Slightly bolder mark

**Change:** Mark scaled up 9% around the tile centre (`scale(1.09)`), keeping the exact same shape and centring. Tile: `#1638C9`.

### alt-2b2-rounder — Rounder eye capsule

**Change:** Corner radius enlarged for a softer look — outer capsule corner r154→r190, inner iris corner r99→r140; same bounding box and trail. Tile: `#1638C9`.

### alt-2b3-dot — Dot pupil + short tail

**Change:** alt-2d's round dot pupil (r88) + short tail cutout applied on the deep-blue tile `#1638C9` (vs alt-2d's `#1E4BFF`).

### alt-2b4-slim — Slimmer eye, longer tail

**Change:** alt-2e's flatter, sleeker eye capsule (190→834 horizontally, 332→680 vertically) + longer tail applied on the deep-blue tile `#1638C9` (vs alt-2e's `#1E4BFF`).

---

## Preview (2b Refinements)

`preview-2b.png` — original alt-2b-deeper + 4 refinements (2b1–2b4) at 512px (top row) and 48px (bottom row) for side-by-side comparison.