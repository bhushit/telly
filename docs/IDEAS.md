# Ideas

Ideas for Telly that we've discussed but not built, with what we already know about each. Add new ones here; when one is built, move its notes to the code or `DESIGN.md` and delete it from this list.

For what other TV home screens do that Telly doesn't, and which of those gaps we'd pick, see [`GAPS.md`](GAPS.md).

Each idea should answer: **what job does it do, and why would we use it over stock Google TV?**

## Next up

### Trailer previews in the hero
Rest on a title for about two seconds and a muted trailer fades in, as Netflix and Apple TV do. Most picks already carry an official trailer (TMDB's YouTube links), and Home already plays them full screen.
- **Constraint:** it plays through YouTube's embedded player, and YouTube's rules don't allow blocking or modifying their player. The title and buttons can't sit on top of a playing trailer. It needs its own clear area of the hero, or the text steps aside while it plays.
- Some trailers can't be embedded; those stay as stills.
- **Do first:** a quick test on the onn for start time, quality and YouTube branding, before designing around it.
- **Do this one together:** we want to be there in person when we try it (2026-12-01).

### ~~Movies from saved recap Shorts~~ (built 2026-12-01)
Now the Watch Later row: see [`tools/clips`](../tools/clips/README.md) and [`DESIGN.md`](../DESIGN.md) → Watch Later. Open follow-ups: the two clips it couldn't place, and a quick check of the one medium-confidence match (*Waiting…*).

### Personal picks
Today's recommendations are TMDB's weekly trending titles, filtered to our US services. They're popular, not personal.
- Seed from what we can see: Continue Watching rows the apps publish, plus saves, opens and trailers watched on Home.
- TMDB has a "recommendations" list per title. Use those for "because you're watching…" picks, filter to our services, and mix them with trending.
- A small change to the existing daily refresh, not a new system.

### A household viewing log (signals for tuning)
What we can and can't know about watching across apps, checked on the onn on 2026-12-01:
- **Continue Watching (Watch Next):** title, episode, progress and last-watched time, but only from apps that publish it. Netflix and Prime Video do; Hulu, Disney+, HBO Max and Apple TV showed none. It lists what's in progress, not a full history; snapshotting it over time shows what was started, advanced and finished.
- **App usage time:** which app was open and for how long (Telly already has this permission). No titles.
- **Now playing (media sessions):** apps tell the system what's playing, for remotes and the Assistant. With notification access (grantable over adb for a personal app), Telly could record the title and progress of whatever is playing in any app. Netflix, Hulu, Apple TV, Prime Video and Spotify all have sessions, but several left the title empty while idle. Test while actually watching, with we there.
- **Telly's own events:** titles opened from Home or Watch Later, trailers, saves, removals, saved clips.
- **Not available:** the Google account's watch history and each service's own history (no public APIs). Netflix lets you download viewing activity by hand, which could be imported now and then.
- Keep it at home: a local log on the TV, synced to the Mac mini for the recommendation agent.
- **Research (2026-12-01).** Reading other apps' playback sessions needs notification access; Android TV has no settings screen for it, but `cmd notification allow_listener` works on the onn (Android 14). Google's own TV launcher uses a notification listener the same way. Community reports (Home Assistant users on Shield and Chromecast with Google TV) say YouTube, Disney+ and HBO Max report real titles, while Netflix and Hulu report only the app name (and Netflix's play/pause state is unreliable). Prime Video and Apple TV are unclear.
- **Tested on real viewing (2026-12-01 to 12-05):** Disney+ reports the show and episode (*The Remarried Empress*, S1:E1 to E10). YouTube reports some video titles. Hulu, Netflix and Apple TV report only that something is playing, never what. For those, the newest Continue Watching entry from the same app is the best guess at the title (Hulu and Netflix both publish one).
- **Done:** Telly has notification access (`NowPlayingListener`, granted over adb; it survives app updates but not an uninstall). It records every playback change to `files/now_playing.jsonl` on the TV and never reads notifications. **Next:** with we there, play something in each app for a minute and read the log to see which apps give titles.
- **Trakt's route to full history:** Trakt's Streaming Scrobbler (VIP, paid) uses Younify's Connect SDK, described as "Plaid for streaming". The user signs in to Netflix, Prime Video, Hulu or Apple TV+ inside the Trakt phone app. The password stays on the phone; what's kept is the signed-in session, which is then used to pull watch history, watchlists, ratings and continue-watching lists from each service's own account pages, since none of them has a public API. Younify's exact mechanics aren't public. Trakt has a public API, so the Mac mini could read the combined history from Trakt.
- **Using Younify directly (checked 2026-12-01):** partner-only and commercial. You apply through a form and get API and SDK keys and a partner portal. There's a one-time implementation fee (amount not published), then a monthly fee per linked account per service, with no free or non-commercial tier (there is a start-up program). It needs our own HTTPS backend and webhooks. Linking happens on a phone or desktop; Younify's servers collect data daily (full history with timestamps and completion, watchlists, continue watching, ratings, TMDB IDs) and serve it through an API. Data stays Younify's, licensed to the partner. Covers Netflix, Hulu, Prime Video, Disney+, HBO Max, Peacock, Apple TV, Paramount+ and more. **Decision (2026-12-01): we doesn't want Trakt or Younify.** The viewing log uses only what the TV itself can see: now playing, Continue Watching snapshots, app usage time and Telly's own events.
- Google TV's own Continue Watching is fed differently: apps send it to Google through the Engage SDK, which Telly can't read.

### Watching stats and a year in review
Raised 2026-12-01. The viewing log, turned into something to enjoy: screen time, favourite genres, which services earn their price, and a December "year in review" in the style of Spotify Wrapped.
- **Time per app** comes from app usage time (already granted), titles or not.
- **Time per title** comes from now playing: play, pause and position changes give minutes actually watched, for apps that report titles. Continue Watching snapshots fill in for Netflix if it reports only its name.
- **Genres, decades, cast and runtime** come from matching titles to TMDB, as Search and the saved clips already do.
- **Services:** hours per app. With subscription prices entered, cost per hour (this ties in with the subscription tracker under agent-fed screens).
- **Patterns:** time of day, weekday versus weekend, binges, shows finished, the longest night.
- **Year in review:** a Telly screen of full-bleed cards with artwork, built on the Mac mini from the synced log, with an agent writing the words.
- **Limits:** it's the household, not each person (one TV, no profiles). Apps that report no titles count as time only.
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
- **Prototype small:** start with the week in review once a week of data exists.
- **Start collecting early.** Android keeps detailed usage history for only a short time, so a year needs our own record: a small daily rollup (minutes per app and per title) on the TV, synced to the Mac mini, never leaving home. Do it once tonight's now-playing test shows which apps report titles.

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

### Pick Tonight
Two people deciding what to watch, in under two minutes: picks across services, keep or skip, a shortlist of two or three, one press to open. Parked because deciding inside one app (with trailer previews) already works well. The cross-service gap matters more once personal picks and trailer previews exist. Its screen still uses the older styles.

### Briefing
One finished edition of a narrated story with a still, a headline, a source and a duration. Still uses the older styles.

### Recommendations from a Worker
Move the daily recommendation refresh to a Cloudflare Worker when we want to tune it often or add a second TV. The feed format is already simple enough.

## Other
- **Meta Portal:** a possible second screen later.
- **Name:** decided 2026-12-05: **Telly**, a retro TV character with a pixel smile (see `design/telly/`). Ideas for the character: a sleepy face on the ambient screen, Telly presenting the year-in-review awards.
