# Ideas

Ideas for Telly that we've discussed but not built, with what we already know about each. Add new ones here; when one is built, move its notes to the code or `DESIGN.md` and delete it from this list.

For what other TV home screens do that Telly doesn't, and which of those gaps we'd pick, see [`GAPS.md`](GAPS.md).

Each idea should answer: **what job does it do, and why would we use it over stock Google TV?**

## Next up

### Trailer previews
Rest on a title for about two seconds and a muted trailer fades in, as Netflix and Apple TV do. **Not in the hero** (decided 2026-12-06); somewhere else, such as a row card, a details panel or a full-width band. Most picks already carry an official trailer (TMDB's YouTube links), and Home already plays them full screen.
- **Constraint:** it plays through YouTube's embedded player, and YouTube's rules don't allow blocking or modifying their player. The title and buttons can't sit on top of a playing trailer. It needs its own clear area of the hero, or the text steps aside while it plays.
- Some trailers can't be embedded; those stay as stills.
- **Do first:** a quick test on the onn for start time, quality and YouTube branding, before designing around it.
- **Do this one together:** we want to be there in person when we try it (2026-12-01).
- **First test on the onn (2026-12-06),** with a throwaway test screen (since removed; Pick Tonight uses what it learned). The IFrame Player API, muted, `controls=0`:
  - **Start:** about 3 s from load to picture (ready at about 1.2 s), about 5 s on the first load after install.
  - **Quality follows the box:** 480p in a three-across row card, 720p in a 520 dp panel, 1080p in a full-width band. Some trailers offer 4K; we still got 1080p.
  - **YouTube chrome:** while loading, and for about 3 s after any playback starts (including autoplay, and again after a seek), it shows the video title, channel, a pause button, Share, "More videos" and the YouTube logo. Pick Tonight hides the player until that has passed; see DESIGN.md. Check this against YouTube's terms.
  - **Captions turn themselves on** when muted, and draw outside a letterboxed picture. `unloadModule('captions')` on ready and on play turned them off.
  - Studio watermarks (NETFLIX, Apple TV) are burned into the video and stay.

### ~~Movies from saved recap Shorts~~ (built 2026-12-01)
Now the Watch Later row: see [`tools/clips`](../tools/clips/README.md) and [`DESIGN.md`](../DESIGN.md) → Watch Later. Open follow-ups: the two clips it couldn't place, and a quick check of the one medium-confidence match (*Waiting…*).

### Personal picks
Today's recommendations are TMDB's weekly trending titles, filtered to our US services. They're popular, not personal.
- Seed from what we can see: Continue Watching rows the apps publish, plus saves, opens and trailers watched on Home.
- TMDB has a "recommendations" list per title. Use those for "because you're watching…" picks, filter to our services, and mix them with trending.
- A small change to the existing daily refresh, not a new system.

### Watch History
**Recording and the page built 2026-12-06** (`History`, `Viewing`; `HistoryActivity` in Apps → Telly, described in DESIGN.md). One entry per viewing session in `files/history.jsonl`: app, when, minutes played, where in the item it started and stopped, its length, finished or partway, and the name with how we know it (`app`, `screen`, `continue_watching`, `inferred`). Unnamed sessions that rolled one into the next are named backwards from the first named one (Hulu's "Up next: Abbott Elementary S1E7" named a Dec 3 binge as E1 to E6). It backfilled the week the old now-playing log held. Cost on the TV: playback updates are folded in memory on a background thread, one write per session, Continue Watching read once a minute after each session ends, nothing while nothing plays; 0–0.2% CPU while Hulu played. Next: **Mark as Watched** on Watch Later; YouTube Shorts' names from the account history on the Mac mini; Continue Watching cards for Disney+ and Apple TV from history.

Discussed 2026-12-06. A household timeline in **Apps → Telly → Watch History** for finding the movie, episode or video we watched. Show the title, episode when known, service when known, and the date, newest first. Let us remove an incorrect entry. For a manual mark, show when it was marked since the actual viewing date may be unknown.

- **Start with what's already on the TV.** Backfill named playback from the retained now-playing logs and manual marks from the `already_watched` events in `signals.jsonl`. Both logs rotate, so older activity may be missing. Pick Tonight already has **Already Watched**. Add **Mark as Watched** to the Watch Later card menu alongside **Remove from Watch Later** and have both screens write to the same local history. A manual mark supplies no viewing time or proof of which service played it.
- **Keep one entry per viewing session.** Combine repeated playback updates for the same session. Preserve separate episodes and later rewatches. Record the source, time, service, title or episode ID when available, and position or duration when reported. Keep user corrections in the history so reprocessing the logs respects them.
- **Fill gaps with Continue Watching.** Snapshot new or advancing playback rows and use a recent change from the same app as evidence when a session lacks a title. Keep uncertain matches out of the named timeline. A disappearing row or an upcoming episode alone gives no reliable completion or identity for the previous episode.
- **Verify coverage on the onn.** Play, pause, seek and exit a title in each service we actually use. Record which ones report a usable title, episode, position, duration or only the playback state. Verify that one viewing session makes one entry, a rewatch makes another, and Telly's trailers and saved clips don't get counted as watching the movie or show. The current logger's five-minute heartbeat depends on an app sending another callback, so verify long steady playback before using it to estimate minutes.
- **Use the same data for analytics.** Playback intervals support viewing time where the evidence is good. App usage supports foreground time by service, including browsing. Saves, opens, trailers and manual marks are their own signals and can show which picks lead to later viewing when the title matches. Keep the first version on the TV and collect reliable sessions before building the weekly review.

#### What the TV can see

What we can and can't know about watching across apps, checked on the onn on 2026-12-01:
- **Continue Watching (Watch Next):** title, episode, progress and last-watched time from apps that publish it. Netflix and Prime Video did in the first check; Hulu appeared in a later check. Disney+, HBO Max and Apple TV showed none in the first check. Snapshots can preserve progress even after a row leaves the list.
- **App usage time:** which app was open and for how long (Telly already has this permission). No titles.
- **Now playing (media sessions):** Telly can read the playback state and metadata that apps publish for remotes and the Assistant. Netflix, Hulu, Apple TV, Prime Video and Spotify exposed sessions in the first check. Several left the title empty while idle.
- **Telly's own events:** titles opened from Home or Watch Later, trailers, saves, removals, saved clips.
- **Not available:** the Google account's watch history and each service's own history (no public APIs). Netflix lets you download viewing activity by hand, which could be imported now and then.
- Keep it at home: a local log on the TV, synced to the Mac mini for the recommendation agent.
- **Research (2026-12-01).** Reading other apps' playback sessions needs notification access; Android TV has no settings screen for it, but `cmd notification allow_listener` works on the onn (Android 14). Google's own TV launcher uses a notification listener the same way. Community reports (Home Assistant users on Shield and Chromecast with Google TV) say YouTube, Disney+ and HBO Max report real titles, while Netflix and Hulu report only the app name (and Netflix's play/pause state is unreliable). Prime Video and Apple TV are unclear.
- **Tested on real viewing (2026-12-01 to 12-05):** Disney+ reported the show and episode (*The Remarried Empress*, S1:E1 to E10). YouTube reported some video titles. Hulu, Netflix and Apple TV reported playback without titles in those tests. Hulu and Netflix also published Continue Watching entries, which can help when their progress changes during the same viewing session.
- **Done:** Telly has notification access (`NowPlayingListener`, granted over adb; it survives app updates but not an uninstall). It records playback state and metadata changes to `files/now_playing.jsonl` on the TV and rotates the log. It never reads notifications.
- **Trakt's route to full history:** Trakt's Streaming Scrobbler (VIP, paid) uses Younify's Connect SDK, described as "Plaid for streaming". The user signs in to Netflix, Prime Video, Hulu or Apple TV+ inside the Trakt phone app. The password stays on the phone; what's kept is the signed-in session, which is then used to pull watch history, watchlists, ratings and continue-watching lists from each service's own account pages, since none of them has a public API. Younify's exact mechanics aren't public. Trakt has a public API, so the Mac mini could read the combined history from Trakt.
- **Using Younify directly (checked 2026-12-01):** partner-only and commercial. You apply through a form and get API and SDK keys and a partner portal. There's a one-time implementation fee (amount not published), then a monthly fee per linked account per service, with no free or non-commercial tier (there is a start-up program). It needs our own HTTPS backend and webhooks. Linking happens on a phone or desktop; Younify's servers collect data daily (full history with timestamps and completion, watchlists, continue watching, ratings, TMDB IDs) and serve it through an API. Data stays Younify's, licensed to the partner. Covers Netflix, Hulu, Prime Video, Disney+, HBO Max, Peacock, Apple TV, Paramount+ and more. **Decision (2026-12-01): we doesn't want Trakt or Younify.** The viewing log uses only what the TV itself can see: now playing, Continue Watching snapshots, app usage time and Telly's own events.
- Google TV's own Continue Watching is fed differently: apps send it to Google through the Engage SDK, which Telly can't read.
- **Tested app by app (2026-12-06, with us at the TV).** Each app was played, paused and skipped while a Mac polled now playing, Continue Watching and the on-screen text (`uiautomator dump`, which sees what an accessibility service sees). Every app we use can be named:

  | App | Title | How far in | Notes |
  |---|---|---|---|
  | Netflix | Continue Watching updates ~5 s after an episode starts | Exact position, play/pause/stop | Only the episode now playing is listed; the one before it is inferred (E2 appears → E1 finished). Autoplay shows as stop then a new item at 0:07 |
  | Prime Video | Continue Watching updates after you stop | Exact position | Now playing carries a per-item ID (`amzn1.dv.gti…`), so episodes in a binge can be counted but only the last is named. The resume point matches the row's progress, which ties a session to its title |
  | Hulu | Continue Watching updates within ~40 s of stopping | Exact position | No title or ID in now playing; matched by resume and stop position (25:23 = 59%, 26:41 = 62% of Grey's S23E3). Only 9 lines in this test, so the earlier 17k-line flood comes from something else |
  | YouTube | Title, channel and length live | Exact position, pause and seek reported | Shorts arrive as separate untitled items with their own length (counted, not named). The app (Cobalt) exposes no screen text and logs no IDs. Names could come from the account's watch history via yt-dlp on the Mac mini, matched to the TV by length; needs YouTube sign-in cookies there (not decided) |
  | Apple TV | Read from the screen: the player shows "S4, E10 · Being Alive, Ted Lasso" | Exact position and length | The only app whose player exposes text. Publishes no Continue Watching |
  | Disney+ | Show, episode and episode name live | Weak: position 0 at start, unknown at stop, no seeks seen | Estimate from time played. Trailers come through titled "… - Trailer". Publishes no Continue Watching, so history could feed Telly's own Continue Watching cards for Disney+ and Apple TV |

  Reading the player screen got nothing from Netflix, Prime, Hulu or YouTube. The Google TV home screen's Continue Watching row is readable as text too, but Telly normally replaces that screen. Still to test: Crunchyroll and HBO Max.

### Watching stats and a year in review
Raised 2026-12-01. The viewing log, turned into something to enjoy: screen time, favourite genres, which services earn their price, and a December "year in review" in the style of Spotify Wrapped.
- **Time in each app** comes from foreground app usage (already granted) and includes browsing time.
- **Viewing time per title** can be estimated from reliable playback intervals. Continue Watching snapshots can supply a title or progress from services that publish them. A seek or a manual mark adds no minutes by itself.
- **Genres, decades, cast and runtime** come from matching titles to TMDB, as Search and the saved clips already do.
- **Services:** measured viewing hours where available and foreground app time where that's what we have. With subscription prices entered, cost per measured viewing hour (this ties in with the subscription tracker under agent-fed screens).
- **Patterns:** time of day, weekday versus weekend, binges, shows finished, the longest night.
- **Year in review:** a Telly screen of full-bleed cards with artwork, built on the Mac mini from the synced log, with an agent writing the words.
- **Limits:** the stats describe the whole household. Title and genre stats cover the viewing we can identify.
- **Presentation: TV-native, not charts.** One idea per screen, big type, the title's art carrying it, watched together from the sofa, Left and Right to move on. A mix of formats, not all awards (decided, 2026-12-01):
  - **Awards for the titles:** categories, nominees as posters, a full-screen winner reveal. *Show of the Year*, *Best Binge*, *Comfort Rewatch*, *The One You Abandoned*, *Latest Night* ("2:14 am on a Tuesday"), *Most Loyal Service*, *Most Surprising Genre*.
  - **Awards for the household:** who you were this year. *Movie Watchers* or *Show Watchers*, *Bingers*, *Weekend Warriors*, *Night Owls*, *Comfort Rewatchers*.
  - **Galleries:** the year's favourites laid out like Home's rows, with real artwork. Top shows, top movies, favourite actors as round photos (as in Search), favourite genres.
  - **Guess first:** "What did you watch most in March?" Pick with the remote before the reveal. A game for two people.
  - **Stats in film language:** a poster for the year ("Starring Comedy, featuring Pedro Pascal"), a cinema ticket stub per film (seat: Sofa), and hours put in human terms.
  - **The year in colour:** one thin strip per night, coloured from that night's artwork. It could also hang on the ambient screen.
  - **End credits:** close with everything watched, rolling slowly like real film credits.
- **Three rhythms, from the same log** (decided, 2026-12-01):
  - **Week in review:** a short set of cards once a week (say Sunday evening, offered on Home rather than forced). It's also where formats get tried on real data, long before December.
  - **Anytime stats:** a page to browse whenever you're curious (a tile in Apps → Telly): this week and this month so far, top titles, hours by service, streaks, a few fun facts. Live, not a report.
  - **Year in review:** the big one in December.
- **The Telly Awards built 2026-12-06** (`MonthActivity`; DESIGN.md, "The Telly Awards"), replacing a first "Your Month" story the same day. Decided with us: every month gets its own awards night rather than one big year in review (the year can later be the months' winners competing again); only real viewing counts (10 minutes and 40% of a film or half an episode); binges span days and there can be several; a cast of leads rather than one star; the mood from genres (plus TMDB keyword tags, since series have no Romance genre); the favourite app crowned (a bubble chart and a genre bar chart were tried and dropped as dashboard charts; gold is the one accent); no nominees or "best" awards (dropped the same day as ceremony for its own sake); a curtain with the gold wordmark at the start and end (Telly himself was tried on the curtain and dropped: it broke the mood). Next ideas: sourced curtain and confetti art or animation, *The One You Abandoned*, new releases versus older titles in the mood, and offering the awards on Home on the 1st of the month.
- **Prototype small:** start with the week in review once a week of data exists.
- **Start collecting early.** Android retains detailed usage events for a few days. A year in review needs a durable local history and daily totals for app time and observed viewing time. [Android usage stats documentation](https://developer.android.com/reference/android/app/usage/UsageStatsManager#queryEvents(long,%20long))

### Return to the same place after Back
After opening a title and pressing Back, Home should land on the same slide or card.

## Ambient screen

### Efficient art, and more of it automatically
See [`tools/met`](../tools/met/README.md) → "Next". The bundled Met set makes the app 31 MB.
- Smaller files (AVIF, or tuned WebP), and decode only what's on screen.
- An agent on the Mac mini or a Cloudflare Worker picks new works on a schedule, checks them against the living-room rules, prepares TV-sized files, and publishes a feed the TV pulls.

### More sources
All free to use; see the reasoning in the 2026-12-01 discussion.
- **Art Institute of Chicago:** CC0 works through a public API.
- **Rijksmuseum, Cleveland, National Gallery of Art, Smithsonian:** CC0 collections, to confirm per collection.
- **Webb and Hubble (ESA):** stunning on a big TV, often wide already. They need a credit line.
- **NASA:** generally free; don't imply endorsement.
- **Our own photos:** through the Mac mini (an album, or "on this day"). Google Photos no longer lets apps read whole libraries.
- **Avoid:** Google Image results, wallpaper sites, Bing daily images, Google Earth View, Apple aerials.

### Portrait works
The 11 portrait paintings from the first set (Van Gogh's self-portrait, *Roses*, *Cypresses*, Vermeer's *Young Woman with a Water Pitcher*, Klimt) were dropped from full screen. They could return in a gallery treatment: hung whole on a lit wall, as the first version did.

### Telly as the TV's screensaver
Register Telly as an Android screensaver, so the ambient screen also shows when another app sits idle. Google TV may limit choosing third-party screensavers, so check on the onn first.

## Agent-fed screens
The direction: the TV is big real estate we own, useful all day, fed by agents on the Mac mini or a Cloudflare Worker. The TV app stays thin and presents what they produce.
- News, such as Hacker News, with related YouTube videos and custom art.
- Photo memories.
- A music or work mode.
- An evening picker with swipe-style personalisation (see Pick Tonight below).
- Checklists.
- A subscription tracker.
- Home notifications, such as the doorbell.

## Screens to revisit

### Pick Tonight → a trailer picker
Two people deciding what to watch, in under two minutes. The old screen (picks, keep or skip, a shortlist, one press to open) still uses the older styles.

- **IMDb and Rotten Tomatoes audience scores** (built 2026-12-07). Pick Tonight and the Watch History quick look show whichever scores [MDBList](https://api.mdblist.com/docs/) has for a title. The personal build can load the yellow IMDb badge and the official Popcornmeter buckets from local artwork. Telly looks up films and series by the TMDB IDs it already has when a personal API key is configured. The free key allows 1,000 requests per day. [MDBList's terms](https://mdblist.com/terms/) defer to third-party terms, and [Rotten Tomatoes](https://www.rottentomatoes.com/help_desk/licensing) takes requests for data and logo licensing. For IMDb alone, the Mac could refresh IMDb's [personal-use ratings file](https://data.imdb.com/non-commercial-datasets/) and join it on TMDB's IMDb IDs. The [linked Python client](https://github.com/jaebradley/rotten_tomatoes_client) wraps undocumented search and browse endpoints from 2017 and has no lookup by title ID.
  - **Scores are saved on the TV across screens and restarts.** The cache uses TMDB media type and ID and keeps the time of the last successful lookup. When a score older than 10 days is next shown, Telly displays the saved score and refreshes once in the background, even if both screens request it. If the refresh fails, Telly keeps the saved scores and backs off briefly. A successful response with no scores lasts one day.

**Discussed and built (2026-12-06)** unless marked open:
- **Where a title came from** (built: a small YouTube, Instagram, bookmark or trending mark with a quiet word). Three sources feed it: titles saved in Telly, YouTube clips and Instagram Reels (`tools/clips`). Show which, quietly, as the hero does with its badge ("From a clip you saved", "From a Reel you saved"). Also decide what Save means for a title that is already a clip or Reel.
- **Removing what we've watched** (built in Pick Tonight: the bookmark takes a title off Watch Later, and titles in Continue Watching are left out; open: doing the same on Home's Watch Later). A title watched from a clip or Reel should be able to leave the list, here and on Home (Home already has *Remove from Watch Later*, which hides a clip title on this TV). Possibly a Remove button beside Save, or done automatically once Continue Watching shows we started it.
- **Not Interested and More Like This** (built, in the ⋯ menu). Undo: Settings → *Hidden from Pick Tonight · Show again* (built).
- **The menus** (built): *Everything ▾ · Movies & Shows ▾ · Any Genre ▾*, genres multi-select, with a wider pool of popular titles on our apps behind them. Open: a better name than "Everything"; a bigger pool if filters run thin.
- **Like and Dislike** (built 2026-12-06, `Taste`): a taste mark in every title menu (Pick Tonight, the hero and Watch Later, Continue Watching, Watch History). Kept apart from Not Interested, which still hides. Next: Personal picks should weigh liked genres and cast up and disliked ones down.
  - **What a rating means** (agreed and built 2026-12-06): Like and Dislike rate the show or film itself, not the pick or its trailer. So the thumbs belong where we've watched (Watch History, Continue Watching, or a title Watch History already knows). In Pick Tonight and Watch Later they would fold into Already Watched ("Already watched 👍 👎": a thumb marks it watched with the rating). Reactions to a trailer stay Save, More Like This and Not Interested. Show the thumbs as one row of two icons, with the focused one's word beside it. Shows are rated by season where the season is known (Watch History, Continue Watching), the whole show elsewhere; per-episode opinions belong to the detailed rating surface below.
  - **A surface to rate what we watched, in detail** (later). Somewhere to sit down and rate the month's or year's watching more finely than a thumb: maybe a dial or stars, what we loved about it (story, acting, look, music, ending), who liked it (if the household splits), "would rewatch", and how it made us feel. It could run as a quick round after The Telly Awards, one poster at a time and fast with the remote, or prompt gently when a show is finished in Watch History. The ratings feed Personal picks and give the awards real favourites.
- **A title page in Watch History** (side-panel quick look built 2026-12-06: poster, facts, where it's on and where it came from, Resume/Trailer/More Like This, what's next, story and cast, Progress with season dots, rating beside Resume, marking seasons watched before Telly; see DESIGN.md. Next, parked 2026-12-06: whether to move from the panel to a full title page; see below). OK on a card opens one place for everything about that show or film, built to grow: where it came from ("Picked in Pick Tonight", by tagging a viewing that starts in an app within about 10 minutes of Pick Tonight or the hero opening it, title checked when the app reports one; the hero's Watch isn't logged yet), the episode timeline by season (what we watched, when, how far), what's next (the next episode, more seasons available, a new season coming, from TMDB's `next_episode_to_air` and `number_of_seasons`), our rating per season (the thumbs), More Like This (TMDB recommendations, opening in Pick Tonight), and the viewings with Remove. Later the detailed rating lives here too. Leaning towards a full-screen page with the title's art, like the hero and Apple TV's product page, rather than widening today's 380 dp side sheet: poster rows and a season timeline need the room.
  - **Panel or full page: parked (2026-12-06).** The quick look has outgrown its 380 dp panel: it already scrolls (the title goes off the top to reach Remove), glancing between titles still means closing it, and seasons, cast and More Like This are squeezed. Claude's recommendation: a full title page for shows and films (backdrop and logo like the hero, Resume and rating up top, seasons as a list, More Like This as a row of real posters, cast with full names, viewings with Remove; Back returns to the card), keeping the small panel for app and YouTube cards. Everything built (progress, marks, ratings, `TitleLookup`, cast to Search, More Like This) carries over; only the layout changes. Plan when picked up: build the page as a prototype behind a switch, compare both on the TV, keep one.
- **Mac mini prepares title facts ahead of time** (later, with the Watch History sync). Not an image server: the TV already caches images in memory and on disk (256 MB), and TMDB's image CDN is fast for first loads. The real waits are lookups, so the Mac mini could resolve TMDB matches, details and cast for Watch History and Watch Later overnight and the TV fetch them in one go, falling back to TMDB when the Mac is asleep. Done instead (2026-12-06): one combined TMDB request per panel, 780-wide art on row cards, a bigger disk cache.
- **Watch Later cards open Pick Tonight** (built 2026-12-06): OK on a card plays its trailer first, with the rest of Watch Later up next.
- **One button on the Home hero** (later). Consider a single action that opens the featured title in Pick Tonight, where Watch, Save and the trailer already live. For now, the hero's Trailer button opens Pick Tonight on the featured title with New & Popular up next.
- **Activity log for Personal picks** (built 2026-12-06): `Signals` records trailers shown, finished, skipped and stopped (how far, how long), saves, removals, not interested, more like this and opens, with source, genres, kind, service and filters. Next: sync it to the Mac mini with the now-playing log, and use it to choose what All shows first.
- **"You started this a while ago"** (later, part of Personal picks). Titles left in Continue Watching for a long time could come back as a gentle suggestion to finish them.
- **Already Watched** (built, in the ⋯ menu): kept apart from Not Interested, so we know what we've seen.
- **Rewatch and classics** (later). Sometimes we want something we loved again, or an old classic rather than this week's new. A *From* option such as *Rewatch* (titles marked Already Watched, finished in Continue Watching, or long gone from it) and *Classics* (highly rated older titles on our apps, from TMDB's discover sorted by rating with a vote floor).
- **Shuffle animation** (later, an easter egg). Each time shuffle deals a new order, the Up Next cards fly in and shuffle like a deck for a second or two.
- **Check mismatched trailers** (open, low priority). A few titles from clips and Reels play the wrong trailer (*Ghost Mansion* played *The Haunted Mansion*): either TMDB lists the wrong video or `tools/clips` matched the wrong title. Few enough to live with for now.
- **Shuffle** (built: on by default, with a small toggle beside the shelves). Watch Later always starts with the same titles in the same order. Shuffle it each time Pick Tonight opens, or offer a Shuffle choice.
- **Trim each trailer's ending** (built: 6 s early). The last seconds are usually credits, a release date or YouTube's suggestions. Move on a few seconds before the end (today it's 1 s).
- **Source, briefly** (built). **Genres** now have their own line; next, they could become filters. Show where a title came from without a sentence taking up space: a small mark (YouTube, Instagram, bookmark) or one word ("Clip", "Reel", "Saved", "Trending") in the metadata line.
- **Runtime** (built in Pick Tonight; open: the hero). For deciding, length matters: a movie's runtime, a show's seasons and episode length. TMDB has `runtime`, `number_of_seasons` and `episode_run_time`. Decide where it goes (the metadata line, beside the rating?) and whether the hero sheds something to make room.

**Built a first version (2026-12-06):** see [`DESIGN.md`](../DESIGN.md) → Pick Tonight. Next: try where filters and genres work best (chips, buttons or categories), the bigger TMDB pool, Not interested, and More like this.

**New direction (2026-12-06):** a dedicated screen for choosing, like the trailer reel Netflix shows after something finishes: trailers play one after another and we save the good ones for later. Netflix's version decides when it appears and what's in it, and has no filters. Ours opens when we want and we choose what feeds it:
- **Sources:** trending, Watch Later (saved clips), the saved list, and "more like this" from TMDB recommendations, which is how a list expands.
- **Filters:** movies or shows, genres, and services, as a clear UI along the top.
- **Playback:** the full-width band from the trailer test (1080p), title and buttons outside the picture, the next trailer starting by itself.
- **Actions:** save, not interested, open in its app, more like this. Saves and skips feed Personal picks.
- **Needs:** a bigger pool than today's trending edition (about 18 titles); TMDB discover by type and genre, filtered to our services, can supply it. Preload the next trailer so there is no 3-second gap.

### ~~Telly Voice (remote mic button + Whistle / Needle 3 / Gemini)~~ (built 2026-12-24)
Built as `VoiceActivity` and `VoiceEngine`; how it looks and behaves is in DESIGN.md, "Telly Voice". The research below is kept because it explains the choices. Raised 2026-12-24. Override the onn 4K Pro remote's Mic/Assistant button so pressing it from anywhere opens Telly's voice listener instead of Google Assistant.
- **Hardware & OS verified (2026-12-24):** onn 4K Pro runs 32-bit Android 14 userland (`armeabi-v7a`, 2.8 GB RAM, 22 GB free). It uses Android's standard `android.app.role.ASSISTANT` + `voice_interaction_service` (currently `com.google.android.katniss`), so Telly can register a `VoiceInteractionService` and take over the Mic button via one-time `adb` setup without breaking Volume hold-to-repeat.
- **Cactus Compute on-device benchmarked on the TV (2026-12-24, `releases/4.2.2/android-armv7`):**
  - **Whistle (16.9 MB STT):** 346–608 ms cold (83–137 ms TTFT, ~39 tok/s), clean on TV commands and phonetic on Indian titles (supports `--audio-keywords`).
  - **Needle 3 (35.3 MB tool-calling):** 1.4–2.4 s warm (`--serve` + `--tool-index` + fixed enums, 79 MB RAM; ~100 MB combined with Whistle). Great on 1-arg commands (`Open Netflix` 0.91–0.97), lower confidence (0.2–0.3) on multi-arg or implicit queries.
- **Settings switch (to compare how each feels):** Settings → Voice → **Hybrid** (Whistle + Needle 3 on-device, falling back to Gemini Flash when confidence < 0.5), **On-device** (Whistle + Needle 3 only), or **Cloud** (Whistle + Gemini Flash / Gemini Audio). Show a quiet toast/badge of which engine answered + latency so it's easy to compare.

### Local theatre showtimes (for In Theatres)
Raised 2026-12-24. For movies in **In Theatres**, show nearby theatres and showtimes right on the TV instead of handing off to Google TV search (`Where to Watch`).
- **Direct on the TV (no Mac mini needed):** use a ZIP saved in Settings/profile (or the location already granted for Local Weather) and call a showtimes API directly from the TV (same build-time key pattern in `~/.config/telly/env` as TMDB and MDBList): e.g. SerpApi's Google Showtimes (100 free lookups/mo), MovieGlu (free dev tier), or Fandango's JSON endpoint. Cache per movie for the day so it only fetches when you actually open a theatrical movie.
- **TV UX:** show today's/tonight's times per nearby theatre (e.g., AMC / Regal / Cinemark) in a side panel or under *Showtimes*, with a QR code to open the ticket page on a phone.

### Briefing
One finished edition of a narrated story with a still, a headline, a source and a duration. Still uses the older styles.

### Recommendations from a Worker
Move the daily recommendation refresh to a Cloudflare Worker when we want to tune it often or add a second TV. The feed format is already simple enough.

## Other
- **Meta Portal:** a possible second screen later.
- **Name:** decided 2026-12-05: **Telly**, a retro TV character with a pixel smile (see `design/telly/`). Ideas for the character: a sleepy face on the ambient screen, Telly presenting the year-in-review awards.
