# Telly clips: Watch Later from saved YouTube and Instagram clips

Movie and series recaps are easy to save on YouTube and hard to act on later: the clip rarely names the film, and the answer is often buried in the comments. This job reads a YouTube playlist of those saved clips, works out which movie or series each one shows, and publishes the list for Telly's **Watch Later** row, with where each title streams.

It runs on a Mac at home and serves the list on the home network. The TV only downloads the finished list.

Muse can also submit films and series from Instagram saves to an authenticated inbox. The same Mac job merges those titles into Watch Later.

## How it works

`clips.py` runs every 6 hours (and at login) under launchd:

1. Reads the playlist with yt-dlp. Public and unlisted playlists need no key. YouTube's own Watch Later list can't be read, so save clips to a playlist of your own.
2. For each new clip, gathers clues: title, description, tags and top comments.
3. Asks Claude to name the work, 12 clips per call, through the signed-in [Claude Code](https://claude.com/claude-code) CLI (`claude -p` with a JSON schema). No API key is needed.
4. Confirms each answer in TMDB (the year must agree within one), then fetches artwork, logo, rating, trailer and US availability on the services Telly knows.
5. Writes `feed/clips.json`, served at `http://<your-mac>.local:8787/clips.json`.

Clues and answers are cached in `~/Library/Application Support/telly-clips/state.json`, so each clip is read and identified once. Availability is checked on every run, and TMDB details refresh weekly. Low-confidence answers, and titles TMDB can't confirm, are listed under `unresolved` and never reach the TV. Deleted and private clips are listed under `unavailable`. The playlist is only read, never changed.

## Set up

You need macOS with Homebrew Python 3, the Claude Code CLI signed in, and a TMDB API read access token.

1. Put your settings in `~/.config/telly/env`:

   ```sh
   TMDB_READ_ACCESS_TOKEN=...
   TELLY_CLIPS_PLAYLIST=PL...   # the list= part of the playlist's URL
   ```

2. Install the two launch agents, a private yt-dlp, and the feed server:

   ```sh
   tools/clips/install.sh
   launchctl kickstart -k gui/$(id -u)/dev.telly.clips   # run now instead of waiting
   tail -f ~/Library/Application\ Support/telly-clips/clips.log
   ```

3. Build the TV app with the feed's address (see the main README):

   ```sh
   export TELLY_CLIPS_URL=http://<your-mac>.local:8787/clips.json
   ```

`tools/clips/uninstall.sh` removes the agents. Add `--all` to remove the cached data as well.

## Daily Instagram imports from Muse

Deploy the Worker in `tools/clips/inbox/` to Cloudflare. Provision a D1 database named `telly-clips-inbox`, set its ID as `database_id` in the Wrangler configuration used for deployment, and apply the migrations with `npx wrangler@4 d1 migrations apply INBOX --remote`. Deploy with `npx wrangler@4 deploy --secrets-file <private-json-file>`. Supply two distinct random secrets of at least 32 characters named `MUSE_UPLOAD_TOKEN` and `TELLY_READ_TOKEN` in that private file.

In `~/.config/telly/env` on the Mac, add `TELLY_INBOX_URL` with the Worker HTTPS URL ending in `/imports` and `TELLY_INBOX_READ_TOKEN` with the read credential. The scheduled refresh checks the inbox every six hours. An inbox-only setup can omit `TELLY_CLIPS_PLAYLIST`.

In Muse, ask for a **Telly Watch Later** custom connector using the Worker's `/openapi.json` URL. The public OpenAPI spec documents the upload operation. Have Muse store the upload credential in its Secure Credentials Store. The connector sends `POST` requests to `/imports` with `Authorization: Bearer …`, `Content-Type: application/json`, and `User-Agent: Telly-Muse/1.0`. Each request can contain up to 100 entries in this format:

```json
{
  "items": [
    {
      "title": "Dune",
      "kind": "movie",
      "year": 2021,
      "source_url": "https://www.instagram.com/reel/EXAMPLE/"
    }
  ]
}
```

Use `movie` or `tv` and the original release year. Use the direct Instagram post or Reel link. The endpoint reports how many entries it added and how many were duplicates. Once a real title imports successfully, ask Muse to check your saved posts daily, send confidently identified films and series, and report any submissions that fail or need approval. Resubmitting the same saves is safe. The Mac confirms the title and year against TMDB, includes a title only once across both sources, and lists unconfirmed guesses under `unresolved`.

## On the TV

`Clips.java` pulls the feed at most every 30 minutes and keeps the last good copy, so Watch Later still works when the Mac is off. Plain HTTP is allowed only to `*.local` hosts (`res/xml/network_security_config.xml`). Removing a title on the TV hides it on that TV only.

Hold OK on an imported title and choose **Your Saved Reel** to revisit the original Instagram post. The TV uses Instagram’s embedded player for public Reels and shows a phone QR code when the embed is unavailable.
