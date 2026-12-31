# Telly's face, ready-made

Telly's shiny face is drawn live in 3D (three.js) in the brand study. On the onn 4K Pro that ran at about 47 fps with drops to 30, and took 2.7 s to show its first frame, so the app plays frames rendered here instead (`FaceView`).

```sh
cd tools/face
npm install                       # Playwright, for its headless Chromium
node render.mjs <folder holding the study's face.js and mesh.js> ../../app/src/main/assets/face
node banner.mjs ../../design/telly/telly-face.svg /tmp/banner.png
cwebp -lossless /tmp/banner.png -o ../../app/src/main/res/drawable-nodpi/banner.webp
```

`render.mjs` drives the face's own springs with a fixed clock and writes one sheet per pose, 8 frames to a row, each 300 × 380 px (1:1 on a 1080p TV), plus `face.json` describing them:

| Sheet | Frames | What |
|---|---|---|
| `still.webp` | 1 | Listening at rest. Decoded at once so the bar opens without waiting |
| `listen.webp` | 20 + 7 | One frame per voice level (from a little stretched to fully squashed), then a blink. The app picks the frame from the live mic level through a spring |
| `think_in.webp`, `think.webp` | 22, 44 | From listening into thinking, then one sway that loops (30 fps) |
| `found.webp` | 39 | A big smile and a bounce; the last frame holds |
| `missed.webp` | 30 | A lopsided, sorry look; the last frame holds |

The poses are the approved prototype's. Change a pose there first, then render again here.
