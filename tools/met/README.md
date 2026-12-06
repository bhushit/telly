# The Met ambient list

`app/src/main/assets/met/` holds the paintings the ambient screen shows: 64 landscape-shaped works hand-picked from The Met's Open Access collection (public domain, CC0). Each is trimmed of frame edges and print margins, scaled to cover a 1920 × 1080 screen (the ambient screen pans across the rest) and saved as WebP. `met.json` gives title, artist and date.

## Adding or removing works

1. Find object IDs on metmuseum.org or with the search API. `/public/collection/v1/search` was retired on 2026-10-01; use `/public/collection/v1.1/search?q=…&hasImages=true&limit=40&offset=0`.
2. Look at every candidate before adding it. The list is for a living room: no nudity, no violent or devotional scenes, no very dark canvases, no prints with colour-calibration strips. Landscape shapes only (wider than about 1.15 : 1), because each work fills the screen.
3. Edit `PICKS` in `build.py` and run it. It makes one request at a time, about a second apart, because The Met's bot protection blocks parallel requests:

   ```sh
   python3 -P -E build.py <out-dir>
   ```

4. Copy `<out-dir>/*.webp` and `met.json` into `app/src/main/assets/met/`.

Images are bundled rather than fetched on the TV, so the ambient screen works offline and never trips The Met's rate limits.

## Next

The bundled set is a first trial. Two things to work out before growing it:

- **Efficiency.** The 64 full-screen WebPs make the app 31 MB, and every image is decoded at full size on the TV. Options: smaller files (AVIF, or lower WebP quality where texture allows), decoding only what is on screen, and keeping a small rolling cache on the TV instead of everything in the APK.
- **Getting more, automatically.** An agent on a home Mac or a Cloudflare Worker could pick new works (The Met, Art Institute of Chicago, Webb/Hubble, your own photos) on a schedule, check them against the same living-room rules, prepare TV-sized files and publish a feed the TV pulls, like the recommendations. The Met blocks rapid or parallel requests, so fetching belongs on the agent side, not on the TV.
