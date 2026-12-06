# Telly

Telly is the launcher's name and character: a small retro TV in glossy, see-through teal plastic, in the style of late-1990s Y2K electronics, with a pixel smile that glows on its screen. It replaced the project's first name, Couch Commander, and its coral couch mark on 2026-12-05. The style was inspired by the Y2K icon set on agentcard.com; Telly was described in words, not copied from that art.

## Files

| File | What it is | Used for |
|---|---|---|
| `telly-master.png` | The chosen render (archive `front-3-straight`), cut out on transparent, 852 px square, no shadow | Source for every raster below |
| `telly-flat.svg` | Flat colour drawing of the same character on a 64-unit grid | Small sizes, the web, anywhere a 3D render doesn't fit |
| `telly-mono.svg` | One-colour version, screen and dials cut out | Themed icons, single-colour use |
| `app/src/main/res/drawable-nodpi/telly.webp` | 384 px from the master | Home's corner mark, Settings, the app icon |
| `app/src/main/res/drawable-nodpi/banner.webp` | 640 × 360 TV banner: Telly and the name on Telly ink (`#172E36`) | Android TV's app rows and settings |
| `app/src/main/res/drawable/telly_icon.xml` | Adaptive icon: the render on ink, `telly_mono.xml` for themed icons | The app icon |

`make_assets.py` rebuilds all three rasters from any render in the archive (`python3 -P -E design/telly/make_assets.py archive/front-3-straight.png`, from `couch/`). Renders on a grey studio floor carry its shadow and reflections into the plastic, so cut-outs are made from versions redrawn on pure white with no floor (ask for that in the edit). Telly is shown without a shadow.

## Archive

`archive/` holds every generation with the exact request that made it, so any of them can be remade or varied. All were generated on 2026-12-05 through BlockRun and Orthogonal, paid per image over [x402](https://www.x402.org) with the Circle CLI.

| File | Model (via) | Price | Notes |
|---|---|---|---|
| `gpt-1` | GPT Image 2 (BlockRun) | $0.065 | Three-quarter view. Liked, but it looks off to the side |
| `gpt-2` | GPT Image 2 (BlockRun) | $0.065 | See-through shell with chrome inside |
| `gpt-3` | GPT Image 2 (BlockRun) | $0.065 | Straight on, notched dials. Liked; used briefly |
| `gpt-4` | GPT Image 2 (BlockRun) | $0.065 | Chunky and tilted |
| `nbp-1` | Nano Banana Pro (Orthogonal) | $0.15 | Paid, but the service failed and returned no image |
| `nbp-2`, `nbp-3` | Nano Banana Pro (BlockRun) | $0.18 each | Small and wide; round smiley |
| `front-1` | GPT Image 2 (BlockRun) | $0.065 | Front, slight turn; the face became a filled emoji |
| `front-2` | GPT Image 2 (BlockRun) | $0.065 | Runner-up: facing you from slightly above, glowing smile. Used briefly on 2026-12-05 |
| `front-3` | GPT Image 2 (BlockRun) | $0.065 | Front, slight turn, leaning in. Picked as "C" |
| `front-3-white` | GPT Image 2 edit (BlockRun) | $0.065 | C redrawn unchanged on pure white, with no floor or shadow, so it cuts out cleanly |
| **`front-3-straight`** | GPT Image 2 edit (BlockRun) | $0.065 | **Chosen.** C standing upright and facing you, on pure white |
| `set-1.jpg`, `set-2.jpg` | | | The comparison sheets |
| `couch/` | | | The previous coral couch mark and banner |

To make a variation (another colour, a sleepy face for the ambient screen), start from `front-3-straight.request.json` (an edit: send the chosen image back with the change, as `image2image`) and change only what's needed. Example:

```sh
circle services pay https://nano.blockrun.ai/api/v1/images/image2image -X POST \
  -d "$(cat edit-request.json)" --address <agent wallet> --chain ARC --max-amount 0.10 -q
```

The response holds the PNG as a base64 data URL in `data[0].url`.
