# Telly

Telly's face: the two l's of "telly" are its eyes, with white catchlights, and a smile sits below. The drawing never changes: always this shape, this far apart. Approved by the owner on 2026-12-31 (9 out of 10). It replaced the retro TV character (now in `archive/retro-tv/`). The lettering starts from Sniglet, an open-licence font (SIL OFL 1.1).

It comes two ways:

- **Flat.** The black face on white, with no name. This is the app icon and the TV tile, and the mark beside the name in Settings. Where there's room for the name, the flat word: the same eyes and smile with the t, e and y around them (the README's banner, chosen by the owner on 2027-01-02).
- **Shiny.** Moulded red plastic that moves. Only when Telly is alive: you're talking to it, or something really is loading. Red ("cherry", `#ff3a1c` with deep `#d81406`) is the only colour in use; no colour setting.

Telly stays off the home screen, the film artwork, the paintings and the Search tile, and there's no start-up animation.

## Files

| File | What it is | Used for |
|---|---|---|
| `telly-face.svg` | The flat face, viewBox `1270 -770 764 1090` | Source for every flat use below |
| `telly-word.svg` | The flat word, black, viewBox `-96 -835 2920 1240`; the eyes and smile are exactly `telly-face.svg`'s | Anywhere the name is written as the mark |
| `docs/screenshots/telly-word-light.svg`, `-dark.svg` | The flat word, black or off-white (`#f4f2ec`), eyes looking around and blinking in a 7 s CSS loop (still when motion is reduced) | The README banner, for GitHub's light and dark themes |
| `telly-shiny.webp` | One frame of the shiny face, listening | Docs and previews |
| `app/src/main/res/drawable/telly_face.xml` | The flat face as a vector | App icon foreground, Settings |
| `app/src/main/res/drawable/telly_mono.xml` | The face in one colour, catchlights cut out | Themed (monochrome) icons |
| `app/src/main/res/drawable/telly_icon.xml` | Adaptive icon: the face on white | The app icon |
| `app/src/main/res/drawable-nodpi/banner.webp` | 640 × 360 TV banner: the face on white, 72% of the height | Android TV's app rows |
| `app/src/main/assets/face/` | The shiny face as frame sheets, one per pose | The voice bar and the Reel loading screen (`FaceView`) |

## Making them

The shiny face is drawn live in 3D (three.js) in the brand study, outside this repo. Live drawing was too slow on the onn 4K Pro (about 47 fps with drops to 30, and 2.7 s before the first frame), so [`tools/face`](../../tools/face/README.md) renders it into frames ahead of time, and draws the banner from `telly-face.svg`.

## Archive

`archive/retro-tv/` holds the previous character, a small retro TV in see-through teal plastic, with its render, flat drawings and `make_assets.py`. `archive/couch/` holds the mark before that. The generations below are of the retro TV.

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
