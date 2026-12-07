#!/usr/bin/env python3
"""Telly clips: turns saved YouTube and Instagram clips into a Watch Later feed for the TV.

Runs on a Mac at home on a schedule (see install.sh). Each run:

1. reads the playlist (yt-dlp; public or unlisted playlists need no key),
2. for clips it hasn't seen, gathers clues: title, description, tags and top comments,
3. asks Claude (through the signed-in Claude Code CLI) to name the movie or show, in batches,
4. confirms each answer in TMDB and fetches artwork, rating, trailer and US availability,
5. writes feed/clips.json, which the TV pulls over the home network.

Only clips it can confirm reach the TV; anything uncertain is listed under "unresolved" for a person to look at.
The playlist is only read, never changed.
"""
import fcntl
import json
import os
import re
import subprocess
import sys
import tempfile
import time
import urllib.parse
import urllib.request
from pathlib import Path

# Settings come from the environment, or from ~/.config/telly/env (KEY=value lines): TMDB_READ_ACCESS_TOKEN, and
# TELLY_CLIPS_PLAYLIST enables YouTube. TELLY_INBOX_URL and TELLY_INBOX_READ_TOKEN enable Muse imports.
CONFIG = Path(os.environ.get("TELLY_CONFIG", Path.home() / ".config" / "telly" / "env"))


def setting(name):
    if os.environ.get(name):
        return os.environ[name]
    if CONFIG.exists():
        for line in CONFIG.read_text().splitlines():
            if line.startswith(name + "="):
                return line.split("=", 1)[1].strip().strip("'\"")
    return ""


PLAYLIST = setting("TELLY_CLIPS_PLAYLIST")
HOME = Path(os.environ.get("TELLY_CLIPS_DATA", Path.home() / "Library" / "Application Support" / "telly-clips"))
STATE = HOME / "state.json"
FEED = HOME / "feed" / "clips.json"
YTDLP = HOME / "venv" / "bin" / "yt-dlp"
CLAUDE = os.environ.get("CLAUDE_BIN", str(Path.home() / ".local" / "bin" / "claude"))
BATCH = 12
DETAILS_MAX_AGE = 7 * 86400
# Bump when details() changes what it reads, so cached details are fetched again on the next run.
DETAILS_VERSION = 2

# TMDB provider IDs for the services Telly knows, in the order to prefer when several carry a title.
# Keep in step with app/src/main/java/dev/couch/home/Service.java.
# Values are Discovery.Service names on the TV.
SERVICES = [(8, "NETFLIX"), (9, "PRIME"), (337, "DISNEY"), (15, "HULU"), (1899, "MAX"), (350, "APPLE"),
            (386, "PEACOCK"), (387, "PEACOCK")]


def log(*parts):
    print(time.strftime("%Y-%m-%d %H:%M:%S"), *parts, flush=True)


def tmdb_token():
    token = setting("TMDB_READ_ACCESS_TOKEN")
    if not token:
        raise SystemExit(f"No TMDB token: set TMDB_READ_ACCESS_TOKEN in the environment or in {CONFIG}")
    return token


def tmdb(path, token):
    req = urllib.request.Request("https://api.themoviedb.org/3/" + path,
                                 headers={"Authorization": "Bearer " + token})
    with urllib.request.urlopen(req, timeout=20) as r:
        return json.load(r)


def ytdlp(*args):
    out = subprocess.run([str(YTDLP), "--no-warnings", *args], capture_output=True, text=True, timeout=300)
    if out.returncode != 0:
        raise RuntimeError(out.stderr.strip().splitlines()[-1] if out.stderr.strip() else "yt-dlp failed")
    return json.loads(out.stdout)


# ------------------------------------------------------------------ 1-2. playlist and clues

def read_playlist():
    data = ytdlp("--flat-playlist", "-J", f"https://www.youtube.com/playlist?list={PLAYLIST}")
    return [(i, e["id"]) for i, e in enumerate(data.get("entries") or []) if e.get("id")]


def clues(video_id):
    v = ytdlp("--skip-download", "--write-comments", "--extractor-args",
              "youtube:max_comments=40,40,0,0;comment_sort=top", "-J",
              f"https://www.youtube.com/watch?v={video_id}")
    comments = sorted(v.get("comments") or [], key=lambda c: -(c.get("like_count") or 0))[:12]
    return {
        "title": v.get("title") or "",
        "channel": v.get("channel") or "",
        "duration": v.get("duration") or 0,
        "description": (v.get("description") or "")[:600],
        "tags": (v.get("tags") or [])[:15],
        "comments": [(c.get("text") or "")[:220] for c in comments],
    }


# ------------------------------------------------------------------ 3. identify with Claude

SYSTEM = (
    "You identify which movie or TV series a YouTube clip comes from. The clips are movie recaps, scenes and "
    "trailers someone saved so they could find the film later. For each clip you get its title, channel, "
    "description, tags and top comments; commenters often name the film. Name the work only when the clues "
    "support it, and give its original release year. Use confidence 'high' when the clues name it or leave no "
    "real doubt, 'medium' when it is very likely, and 'low' (with kind 'unknown' if needed) when you are "
    "guessing. Never invent a title to fill the field."
)

SCHEMA = {
    "type": "object",
    "properties": {
        "results": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {
                    "video": {"type": "string"},
                    "kind": {"type": "string", "enum": ["movie", "tv", "unknown"]},
                    "title": {"type": "string"},
                    "year": {"type": ["integer", "null"]},
                    "confidence": {"type": "string", "enum": ["high", "medium", "low"]},
                    "evidence": {"type": "string"},
                },
                "required": ["video", "kind", "title", "year", "confidence", "evidence"],
                "additionalProperties": False,
            },
        }
    },
    "required": ["results"],
    "additionalProperties": False,
}


def identify(batch):
    """batch: list of (video_id, clues). Returns {video_id: answer}."""
    lines = []
    for vid, c in batch:
        lines.append(f"## video {vid}\nTitle: {c['title']}\nChannel: {c['channel']}\nLength: {c['duration']}s\n"
                     f"Description: {c['description']}\nTags: {', '.join(c['tags'])}\nTop comments:\n"
                     + "\n".join(f"- {t}" for t in c["comments"]))
    prompt = "Identify the movie or series for each clip below. Return one result per video.\n\n" + "\n\n".join(lines)
    out = subprocess.run(
        [CLAUDE, "-p", prompt, "--output-format", "json", "--json-schema", json.dumps(SCHEMA),
         "--system-prompt", SYSTEM, "--tools", "", "--strict-mcp-config", "--setting-sources", "",
         "--no-session-persistence"],
        capture_output=True, text=True, timeout=600, cwd=str(HOME))
    if out.returncode != 0:
        raise RuntimeError("claude failed: " + out.stderr.strip()[-300:])
    envelope = json.loads(out.stdout)
    result = envelope.get("structured_output")
    if result is None:
        text = envelope.get("result", "")
        result = json.loads(text[text.find("{"): text.rfind("}") + 1])
    return {r["video"]: r for r in result.get("results", [])}


# ------------------------------------------------------------------ 4. confirm in TMDB

def best_backdrop(images):
    best, top = "", 0
    for img in images:
        w, h = img.get("width", 0), img.get("height", 0)
        if w < 1280 or h < 720 or abs(w / h - 16 / 9) > .04:
            continue
        quality = (10_000 if img.get("iso_639_1") is None else 0) + min(w, 3840)
        if quality > top:
            best, top = img["file_path"], quality
    return best


def best_logo(logos):
    neutral = ""
    for l in logos:
        path = l.get("file_path", "")
        if not path.endswith(".png"):
            continue
        if l.get("iso_639_1") == "en":
            return path
        if not neutral and l.get("iso_639_1") is None:
            neutral = path
    return neutral


def rating_of(item, show):
    rows = (item.get("content_ratings" if show else "release_dates") or {}).get("results", [])
    for row in rows:
        if row.get("iso_3166_1") != "US":
            continue
        if show:
            return (row.get("rating") or "").strip()
        for d in row.get("release_dates", []):
            if (d.get("certification") or "").strip():
                return d["certification"].strip()
    return ""


# TMDB returns only English videos with language=en-US. Many Indian, Korean and European titles file their trailer
# under the original language, so ask for those too; trailer_of still prefers an English one.
# Keep in step with Discovery.VIDEO_LANGUAGES on the TV.
VIDEO_LANGUAGES = "en,null,hi,ta,te,ml,kn,mr,bn,pa,gu,ko,ja,zh,es,fr,de,it,pt,tr,th,id"


def trailer_of(videos):
    """An official English trailer, then an official one in any language, then any trailer, then a teaser."""
    def rank(v):
        trailer, official = v.get("type") == "Trailer", v.get("official")
        if trailer and official and v.get("iso_639_1") == "en":
            return 0
        return 1 if trailer and official else 2 if trailer else 3 if v.get("type") == "Teaser" else None
    found = [(rank(v), i, v["key"]) for i, v in enumerate(videos)
             if v.get("site") == "YouTube" and v.get("key") and rank(v) is not None]
    return min(found)[2] if found else ""


def title_key(title):
    return "".join(c for c in title.casefold() if c.isalnum())


def find(answer, token, exact_title=False):
    """TMDB id for an answer, or None. The year must agree within a year when one was given."""
    kind = "tv" if answer["kind"] == "tv" else "movie"
    q = urllib.parse.quote(answer["title"])
    year_key = "first_air_date_year" if kind == "tv" else "year"
    year = answer.get("year")
    tries = [f"search/{kind}?query={q}&{year_key}={year}&language=en-US"] if year else []
    tries.append(f"search/{kind}?query={q}&language=en-US")
    name_field = "name" if kind == "tv" else "title"
    for path in tries:
        matches = []
        for r in tmdb(path, token).get("results", [])[:5]:
            date = r.get("release_date") or r.get("first_air_date") or ""
            if year and date and abs(int(date[:4]) - year) > 1:
                continue
            key = f"{kind}/{r['id']}"
            if not exact_title:
                return key
            names = (r.get(name_field) or "", r.get("original_" + name_field) or "")
            if date and title_key(answer["title"]) in {title_key(name) for name in names}:
                matches.append((abs(int(date[:4]) - year), key))
        if matches:
            matches.sort()
            return matches[0][1] if len(matches) == 1 or matches[0][0] < matches[1][0] else None
    return None


def details(key, token):
    show = key.startswith("tv/")
    item = tmdb(f"{key}?append_to_response=images,videos,{'content_ratings' if show else 'release_dates'}"
                "&include_image_language=null,en&language=en-US"
                f"&include_video_language={VIDEO_LANGUAGES}", token)
    backdrop = best_backdrop(item.get("images", {}).get("backdrops", []))
    if not backdrop and item.get("backdrop_path"):
        backdrop = item["backdrop_path"]
    logo = best_logo(item.get("images", {}).get("logos", []))
    return {
        "key": key,
        "title": item.get("name") if show else item.get("title"),
        "year": ((item.get("first_air_date") if show else item.get("release_date")) or "")[:4],
        "genres": " · ".join(g["name"] for g in item.get("genres", [])[:2]),
        "description": item.get("overview") or "",
        "art": "https://image.tmdb.org/t/p/original" + backdrop if backdrop else "",
        "logo": "https://image.tmdb.org/t/p/w500" + logo if logo else "",
        "rating": rating_of(item, show),
        "trailer": trailer_of(item.get("videos", {}).get("results", [])),
        "homepage": item.get("homepage") or "",
        "fetched": time.time(),
        "version": DETAILS_VERSION,
    }


def availability(key, token):
    us = tmdb(f"{key}/watch/providers", token).get("results", {}).get("US", {})
    offered = {p["provider_id"] for p in us.get("flatrate", [])}
    for pid, name in SERVICES:
        if pid in offered:
            return name, False
    return None, bool(us.get("rent") or us.get("buy"))


# ------------------------------------------------------------------ run

def write_json(path, data):
    with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=path.parent, delete=False) as output:
        tmp = Path(output.name)
        try:
            json.dump(data, output, indent=1, ensure_ascii=False)
            output.close()
            tmp.replace(path)
        finally:
            tmp.unlink(missing_ok=True)


def poll_inbox(state, url, token):
    endpoint = urllib.parse.urlsplit(url)
    if (endpoint.scheme != "https" or not endpoint.hostname or endpoint.username is not None
            or endpoint.path != "/imports" or endpoint.query or endpoint.fragment):
        raise ValueError("TELLY_INBOX_URL must be an HTTPS /imports endpoint")
    if not token:
        raise ValueError("TELLY_INBOX_READ_TOKEN is missing")
    inbox = state.setdefault("instagram", {})
    cursor = state.get("inbox_cursor", 0)
    added = 0
    for _ in range(10):
        request = urllib.request.Request(f"{url}?after={cursor}", headers={"User-Agent": "Telly-Clips/1.0"})
        request.add_unredirected_header("Authorization", f"Bearer {token}")
        with urllib.request.urlopen(request, timeout=20) as response:
            if response.geturl() != request.full_url:
                raise ValueError("Inbox redirected")
            body = response.read(256 * 1024 + 1)
            if len(body) > 256 * 1024:
                raise ValueError("Inbox response is too large")
            page = json.loads(body)["items"]
        if not page:
            break
        for entry in page:
            if type(entry["id"]) is not int or entry["id"] <= cursor:
                raise ValueError("Inbox entries are out of order")
            cursor = entry["id"]
        # Save the cursor and its submissions together so a failed refresh can be retried safely.
        for entry in page:
            inbox[str(entry["id"])] = {"answer": {k: entry[k] for k in ("kind", "title", "year")},
                                       "source_url": entry["source_url"]}
        state["inbox_cursor"] = cursor
        write_json(STATE, state)
        added += len(page)
    log(f"Instagram inbox: {added} new submissions")


def refresh_playlist(state, now):
    videos = state["videos"]

    playlist = read_playlist()
    log(f"playlist has {len(playlist)} available clips")
    now = time.time()
    for position, vid in playlist:
        v = videos.setdefault(vid, {"firstSeen": now})
        v["position"] = position
        v["inPlaylist"] = True
    present = {vid for _, vid in playlist}
    for vid, v in videos.items():
        if vid not in present:
            v["inPlaylist"] = False

    for _, vid in playlist:
        v = videos[vid]
        if "clues" in v or v.get("gone"):
            continue
        try:
            v["clues"] = clues(vid)
        except Exception as e:
            log("clues failed", vid, e)
            if "unavailable" in str(e).lower() or "terminated" in str(e).lower():
                v["gone"] = True
        time.sleep(1)
        write_json(STATE, state)

    pending = [(vid, videos[vid]["clues"]) for _, vid in playlist
               if "clues" in videos[vid] and "answer" not in videos[vid]]
    for i in range(0, len(pending), BATCH):
        batch = pending[i:i + BATCH]
        try:
            answers = identify(batch)
        except Exception as e:
            log("identify failed", e)
            continue
        for vid, _ in batch:
            if vid in answers:
                videos[vid]["answer"] = answers[vid]
        write_json(STATE, state)
        log(f"identified {len(answers)} of {len(batch)}")
    return playlist


def feed_item(video, token, now, exact_title=False):
    if "tmdb" not in video:
        video["tmdb"] = find(video["answer"], token, exact_title=exact_title)
    if not video["tmdb"]:
        return None
    cached = video.get("details", {})
    if now - cached.get("fetched", 0) > DETAILS_MAX_AGE or cached.get("version") != DETAILS_VERSION:
        video["details"] = details(video["tmdb"], token)
    service, rent = availability(video["tmdb"], token)
    item = {k: v for k, v in video["details"].items() if k not in ("fetched", "version")}
    return {**item, "service": service, "rent": rent}


def refresh(state, inbox_url):
    now = time.time()
    token = tmdb_token()
    videos = state["videos"]
    if inbox_url:
        try:
            poll_inbox(state, inbox_url, setting("TELLY_INBOX_READ_TOKEN"))
        except (OSError, ValueError, KeyError, TypeError) as e:
            log("Instagram inbox refresh failed:", type(e).__name__)

    playlist = []
    if PLAYLIST:
        try:
            playlist = refresh_playlist(state, now)
        except (OSError, ValueError, RuntimeError, subprocess.TimeoutExpired) as e:
            log("YouTube refresh failed:", type(e).__name__)
            playlist = [(v["position"], vid) for vid, v in videos.items() if v.get("inPlaylist")]

    items, unresolved, gone = [], [], []
    for position, vid in playlist:
        v = videos[vid]
        if "clues" not in v:
            # Deleted, private, or from a terminated channel: nothing to identify.
            gone.append(vid)
            continue
        clip = {"id": vid, "title": v.get("clues", {}).get("title", ""),
                "long": (v.get("clues", {}).get("duration") or 0) > 180}
        a = v.get("answer")
        if not a or a["kind"] == "unknown" or a["confidence"] == "low":
            unresolved.append({"clip": clip, "reason": a["evidence"] if a else "no answer yet",
                               "guess": a["title"] if a else ""})
            continue
        try:
            item = feed_item(v, token, now)
        except Exception as e:
            log("tmdb failed", vid, e)
            continue
        if not item:
            unresolved.append({"clip": clip, "reason": "not found in TMDB", "guess": a["title"]})
            continue
        items.append({**item, "clip": clip, "confidence": a["confidence"], "position": position})

    # Keep the YouTube clip action when both sources identify the same title.
    items.sort(key=lambda it: -it["position"])
    youtube = {}
    for item in items:
        youtube.setdefault(item["key"], item)
    instagram = {}
    for entry_id, entry in reversed(state.get("instagram", {}).items()):
        try:
            item = feed_item(entry, token, now, exact_title=True)
        except Exception as e:
            log("Instagram TMDB lookup failed", entry_id, type(e).__name__)
            continue
        if not item:
            unresolved.append({"reason": "no unambiguous Instagram match in TMDB", "guess": entry["answer"]["title"]})
            continue
        source = urllib.parse.urlsplit(entry.get("source_url", ""))
        reel = re.fullmatch(r"/reel/([A-Za-z0-9_-]{1,64})/", source.path)
        if source.scheme == "https" and source.netloc == "www.instagram.com" and reel:
            item = {**youtube.get(item["key"], item), "instagram_reel": reel[1]}
        else:
            item = youtube.get(item["key"], item)
        first = instagram.setdefault(item["key"], item)
        if "instagram_reel" in item and "instagram_reel" not in first:
            first["instagram_reel"] = item["instagram_reel"]

    write_json(STATE, state)
    unique = list(instagram.values()) + [it for it in youtube.values() if it["key"] not in instagram]
    feed = {"updated": int(now), "playlist": PLAYLIST, "items": unique, "unresolved": unresolved,
            "unavailable": gone}
    write_json(FEED, feed)
    on = sum(1 for it in unique if it["service"])
    log(f"feed: {len(unique)} titles ({on} on our services, {len(unique) - on} to rent or elsewhere), "
        f"{len(unresolved)} unresolved, {len(gone)} unavailable on YouTube")


def main():
    inbox_url = setting("TELLY_INBOX_URL")
    if not PLAYLIST and not inbox_url:
        raise SystemExit(f"Set TELLY_CLIPS_PLAYLIST or TELLY_INBOX_URL in the environment or in {CONFIG}")
    HOME.mkdir(parents=True, exist_ok=True)
    FEED.parent.mkdir(parents=True, exist_ok=True)
    with (HOME / "refresh.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        state = json.loads(STATE.read_text()) if STATE.exists() else {"videos": {}}
        refresh(state, inbox_url)


if __name__ == "__main__":
    sys.exit(main())
