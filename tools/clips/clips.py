#!/usr/bin/env python3
"""Telly clips: turns a YouTube playlist of saved movie-recap clips into a Watch Later feed for the TV.

Runs on a Mac at home on a schedule (see install.sh). Each run:

1. reads the playlist (yt-dlp; public or unlisted playlists need no key),
2. for clips it hasn't seen, gathers clues: title, description, tags and top comments,
3. asks Claude (through the signed-in Claude Code CLI) to name the movie or show, in batches,
4. confirms each answer in TMDB and fetches artwork, rating, trailer and US availability,
5. writes feed/clips.json, which the TV pulls over the home network.

Only clips it can confirm reach the TV; anything uncertain is listed under "unresolved" for a person to look at.
The playlist is only read, never changed.
"""
import json
import os
import subprocess
import sys
import time
import urllib.parse
import urllib.request
from pathlib import Path

# Settings come from the environment, or from ~/.config/telly/env (KEY=value lines): TMDB_READ_ACCESS_TOKEN, and
# TELLY_CLIPS_PLAYLIST, the ID of the YouTube playlist of saved clips.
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
HOME = Path.home() / "Library" / "Application Support" / "telly-clips"
STATE = HOME / "state.json"
FEED = HOME / "feed" / "clips.json"
YTDLP = HOME / "venv" / "bin" / "yt-dlp"
CLAUDE = os.environ.get("CLAUDE_BIN", str(Path.home() / ".local" / "bin" / "claude"))
BATCH = 12
DETAILS_MAX_AGE = 7 * 86400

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


def trailer_of(videos):
    for v in videos:
        if v.get("site") == "YouTube" and v.get("type") == "Trailer" and v.get("official"):
            return v.get("key", "")
    for v in videos:
        if v.get("site") == "YouTube" and v.get("type") == "Trailer":
            return v.get("key", "")
    return ""


def find(answer, token):
    """TMDB id for an answer, or None. The year must agree within a year when one was given."""
    kind = "tv" if answer["kind"] == "tv" else "movie"
    q = urllib.parse.quote(answer["title"])
    year_key = "first_air_date_year" if kind == "tv" else "year"
    year = answer.get("year")
    tries = [f"search/{kind}?query={q}&{year_key}={year}&language=en-US"] if year else []
    tries.append(f"search/{kind}?query={q}&language=en-US")
    for path in tries:
        for r in tmdb(path, token).get("results", [])[:5]:
            date = r.get("release_date") or r.get("first_air_date") or ""
            if year and date and abs(int(date[:4]) - year) > 1:
                continue
            return f"{kind}/{r['id']}"
    return None


def details(key, token):
    show = key.startswith("tv/")
    item = tmdb(f"{key}?append_to_response=images,videos,{'content_ratings' if show else 'release_dates'}"
                "&include_image_language=null,en&language=en-US", token)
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
    }


def availability(key, token):
    us = tmdb(f"{key}/watch/providers", token).get("results", {}).get("US", {})
    offered = {p["provider_id"] for p in us.get("flatrate", [])}
    for pid, name in SERVICES:
        if pid in offered:
            return name, False
    return None, bool(us.get("rent") or us.get("buy"))


# ------------------------------------------------------------------ run

def main():
    if not PLAYLIST:
        raise SystemExit(f"No playlist: set TELLY_CLIPS_PLAYLIST in the environment or in {CONFIG}")
    HOME.mkdir(parents=True, exist_ok=True)
    FEED.parent.mkdir(parents=True, exist_ok=True)
    state = json.loads(STATE.read_text()) if STATE.exists() else {"videos": {}}
    videos = state["videos"]
    token = tmdb_token()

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
        STATE.write_text(json.dumps(state, indent=1))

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
        STATE.write_text(json.dumps(state, indent=1))
        log(f"identified {len(answers)} of {len(batch)}")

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
            if "tmdb" not in v:
                v["tmdb"] = find(a, token)
            if not v["tmdb"]:
                unresolved.append({"clip": clip, "reason": "not found in TMDB", "guess": a["title"]})
                continue
            if now - v.get("details", {}).get("fetched", 0) > DETAILS_MAX_AGE:
                v["details"] = details(v["tmdb"], token)
            service, rent = availability(v["tmdb"], token)
        except Exception as e:
            log("tmdb failed", vid, e)
            continue
        d = v["details"]
        items.append({**{k: d[k] for k in ("key", "title", "year", "genres", "description", "art", "logo",
                                           "rating", "trailer", "homepage")},
                      "service": service, "rent": rent, "clip": clip, "confidence": a["confidence"],
                      "position": position})
    STATE.write_text(json.dumps(state, indent=1))

    # Newest saves first: new clips are added at the end of a playlist.
    items.sort(key=lambda it: -it["position"])
    seen, unique = set(), []
    for it in items:
        if it["key"] in seen:
            continue
        seen.add(it["key"])
        unique.append(it)
    feed = {"updated": int(now), "playlist": PLAYLIST, "items": unique, "unresolved": unresolved,
            "unavailable": gone}
    tmp = FEED.with_suffix(".tmp")
    tmp.write_text(json.dumps(feed, indent=1, ensure_ascii=False))
    tmp.replace(FEED)
    on = sum(1 for it in unique if it["service"])
    log(f"feed: {len(unique)} titles ({on} on our services, {len(unique) - on} to rent or elsewhere), "
        f"{len(unresolved)} unresolved, {len(gone)} unavailable on YouTube")


if __name__ == "__main__":
    sys.exit(main())
