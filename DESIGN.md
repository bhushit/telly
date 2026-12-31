# Telly design rules

Telly is the launcher's name (formerly Couch Commander); the code and package still say `couch`. Its face and logo files are in [`design/telly/`](design/telly/README.md): use them, never draw a new one. The flat face (black on white, no name) is the app icon, the TV banner, and the mark beside the name in Settings. The shiny red face (`FaceView`) appears only when Telly is alive: in the voice bar, and while a Reel loads. The Telly Awards' wordmark is lettering only: Telly on the curtain didn't suit the mood (2026-12-06). Home carries no logo: it would be decoration with no job, and the hero art reads cleaner without it.

These rules keep every Telly screen at the polish of the Apple TV app. They were set on 2026-12-01 from [measurements of the Apple TV app](design/reference/README.md) on a 1080p TV, then checked on an onn 4K Pro. Each value is also a token in [`Tv.java`](app/src/main/java/dev/couch/home/Tv.java). Build new screens from those tokens. If a screen needs something new, add it to both places instead of inlining a number.

**Borrow from Apple first.** When a pattern exists in the Apple TV app or tvOS, start from it and adapt it. Invent only where Apple has no answer.

The Apple screens we borrow from, with their measurements, are in [`design/reference/`](design/reference/README.md). Look at them before changing a screen they cover. When you borrow a new pattern, add it there and say what it teaches.

Sizes are dp on the onn's 960 × 540 dp surface (1080p, density 2). Measured from a photo at 1080p, 1 dp ≈ 2 px.

## Type

Each step down the ladder is quieter by **weight and opacity as well as size**. Before this rule, every line used one weight and one colour, so size was the only cue and the hierarchy read flat.

| Role | Token | Size | Weight | White at |
|---|---|---|---|---|
| A host's line on a Telly Awards card | `LINE` | 44 | Limelight | 100%, its fact in solid gold |
| The sentence beneath that line | `ASIDE` | 17 | Medium | 85% |
| Title (no logo available) | `TITLE` | 30 | Inter Display Bold | 100% |
| Section header | `HEADER` | 16 | Inter SemiBold | 100% |
| Card title (beneath the focused card) | `CARD_TITLE` | 14 | SemiBold | 100% |
| Metadata line | `META` | 13 | SemiBold | 92% |
| Button label | `BUTTON` | 13 | SemiBold | 100%, dark ink on focus |
| Description | `BODY` | 13 | Medium | 78% |
| Card detail | `DETAIL` | 12 | Medium | 78% |
| Badge | `BADGE` | 11 | SemiBold | 100% |
| Rating box | `RATING` | 9 | SemiBold | 85% |

- Use three weights only: display bold for titles, semibold for labels, medium for reading text.
- Metadata sits **above** the description and is brighter and bolder. A genre line smaller than the description inverts the hierarchy.

## The hero

Top to bottom, as on Apple TV:

1. **Badge, only when it's true and timely:** "New Episode Friday", "New Season Wednesday", "New Series", "New Release". It's computed from TMDB air dates. With nothing new, show no badge. Never use filler.
2. **Title logo** from TMDB, at most 250 × 76 dp, aligned left. Turn dark logos white. Fall back to the typeset `TITLE` in at most two balanced lines.
3. **Metadata line:** an 18 dp service mark, then "TV Show · Crime · Thriller", then an outlined rating box.
4. **Description:** whole sentences that fill about two lines (`Discovery.logline`), in a column 31% of the screen wide. A stub such as "Paris, 1830." brings the next sentence with it.
5. **Actions:** a labelled primary pill (▶ Watch), then round icon buttons, all 34 dp tall.

For featured titles, **Trailer** opens Pick Tonight on the selected movie or show with **New & Popular** up next. Back returns to that title with Trailer focused.

Spacing: badge 12 → logo 12 → metadata 11 → description 18 → actions 16 → page dots.

## Layout and sections

- **One left edge.** Text blocks, the first app tile's *face* and the first card's *face* all start at `INSET` (44 dp). Focus rings and lifts sit outside that line, so the grid stays straight.
- **Rows share a grid.** Faces are `GAP` (16 dp) apart in every row. Six app tiles or four cards exactly fill the column between the insets (`Tv.faceWidth`). The next tile past the right edge peeks to show the row scrolls.
- **Rows stack, as in the Apple TV app.** Below the apps come Continue Watching, then Watch Later, one under another, each with its header. Down and Up move between them. Focus lands on the card nearest the one you left.
- **The next row peeks.** At rest, the first row's header and the top `PEEK` (26 dp) of its cards show below the apps. In a row, the page scrolls so that row sits low on the screen with the next row's header and card tops peeking below. The last row rests on the bottom margin. Never leave a header at the screen edge with nothing under it.
- **Headers belong to the row below them.** Leave more space above a header (row padding plus `SECTION`) than below it (12 dp to the card faces).
- **Cards are artwork only**, as in the Apple TV app. Don't print text over art: it fights the title lettering the art already has. Show progress as an inset 4 dp bar over a short bottom shade. Under the *focused* card only, show its title, then the service mark and time left ("Up next" for a next episode), `CAPTION_GAP` (8 dp) below the face. Reserve that space so the row never shifts. A card without art shows its title centred instead.
- Leave `SAFE_BOTTOM` (28 dp) under a fully open row.
- Centre the page dots on the screen, not on the text column.

## Focus

- **Buttons change colour, never size.** At rest: dark glass with a hairline edge. Focused: solid `FOCUS_FILL` with `FOCUS_INK` icon and label (`Tv.buttonSurface`). Scaling a button let it spill out of its row and get clipped.
- **Tiles, cards and posters have no focus ring.** As on Apple TV, the focused one grows (app tiles 1.1, cards and posters 1.08, people 1.1) and rises on a deep shadow. Their rows reserve room for it (`LIFT`, `RING`), so nothing is clipped. A white ring sat apart from the face with a dark gap, and on cards it showed only in pieces.
- Always make it clear what OK will act on.

## Motion

Nothing on screen should pop in or snap. Durations and easing live in `Tv` (`QUICK` 120 ms for focus, `STANDARD` 240 ms for things appearing, `SLOW` 420 ms for artwork while browsing, `CALM` 800 ms for artwork changing by itself). Things entering ease out (`Tv.ENTER`); things leaving ease in (`Tv.EXIT`) and are a little quicker, so the next thing never waits. Focus and the chosen action always move at once, never after an animation finishes. When the person has turned animations off (`Tv.motion()` is false), every change is immediate.

| Moment | Motion |
|---|---|
| Focus on a button, menu item or settings row | The colours fade between rest and focus (`Tv.focus`), starting from wherever they are, so sweeping along a row never flashes. Size never changes. |
| Focus on a tile or card | Grows (tiles 1.1, cards 1.08) and rises on a deep shadow. No ring. |
| OK pressed on a tile or card | Dips about 5% while held, then springs back: the tvOS "click" (`Tiles.Ring`). |
| Up into the hero | The text rises 14 dp and fades in; the shade behind it fades with it. Leaving fades out quickly. |
| Left/Right through titles | The old title slips away the way you're going and the new one slides in after it, while the artwork crossfades. |
| Slideshow turning by itself | A slow crossfade (`CALM`). |
| Home → Apps → Settings | The new page settles in from 3% larger while the old one fades and recedes; Back reverses it. |
| App menu | Grows out of the tile's side (scale 0.92 → 1) as the page dims; closing fades it away. |
| App moved, added or removed | Tiles glide to their new places (`Reflow`); an app added to Home travels from More Apps up into On Home. |
| Toast | Drops in from the top and fades. |

## Pages: Apps and Settings

Full-screen pages share one frame: `Tv.pageBackground()`, a `PAGE` title at the inset (`PAGE_TOP` from the top), and sections with `HEADER` labels. Back returns to the page you came from, with focus on the tile that opened it.

- **Apps** has three sections. *On Home* is a 6-column grid in Home's order. *More Apps* lists everything else alphabetically and ends with **Get More Apps** (the Play Store). *Telly* holds Search, Pick Tonight, Watch History and Settings. The Play Store and Android Settings apps aren't listed separately, because those tiles stand in for them. Tiles are the same as Home's (`Tiles.app`) at the same size and grid. Rows that scroll off the top fade into the page. A quiet `LABEL` hint at the top right says "Hold OK on an app for options".
- **Settings** follows tvOS: the mark and version on the left, and grouped rows on the right (`LABEL` group names). Each row has its name in `ROW`, its current value in `BODY`, and › when it goes somewhere. Rows rest on faint glass and fill white on focus. Credits go at the bottom of the list, never floating.

## Telly as Home

Telly is the TV's home screen. Pressing Home anywhere (in an app, on Search, in a menu, during the ambient screen) returns to Telly's Home at rest. Back on Telly's Home does nothing, as on any home screen. Google TV's launcher stays installed underneath: the helper (`HomeRedirect`) opens Telly whenever Google's home screen would appear, and leaves Google's search and title pages alone. Settings → TV → Home Button shows whether it's on.

## Search

Borrowed from the Apple TV app's Search ([reference](design/reference/README.md#apple-tv-app-search)). Opened from the **Search** tile at the start of Home's app row (the magnifier alone, at 34 dp: it needs no word, while All Apps' grid icon keeps its label) (as Google TV and the Apple TV app put Search first), or from Apps → Telly. Home still opens with focus on the first app, so Search is one press Left and OK never opens it by accident.

- **The prompt is the title.** A magnifier and "Movies, Shows and People" in `PAGE`, dimmed to 40% until something is typed; then the words typed, in white.
- **The keyboard** sits at the inset: the mic and an abc / 123 switch, then a to z six keys wide (`KEY` 30 dp squares, `KEY_GAP` 4 dp apart), then SPACE, delete and CLEAR, two keys wide each. Letters use `KEY`; words use `BUTTON`. Only the focused key fills, white with dark ink. Results update about a third of a second after typing pauses; there's no Enter. A phone or hardware keyboard types too.
- **The mic** opens Google's voice typing (the Google app's listening screen) and puts the words in the prompt, then moves focus to what they found.
- **Before typing:** Recent Searches as pills (ending with Clear), then This Week's picks.
- **Results** are rows under a hairline: *On Your Apps* (an installed app of ours carries it), *Not on Your Apps* ("On Paramount+", "Free on Tubi TV", "Rent or buy"), then *People*. Titles that can't be watched anywhere in the US are left out. Rows keep TMDB's order.
- **Posters** are portrait, `POSTER` 112 dp wide, artwork only; the title and where it streams show beneath the focused poster. The caption may run wider than the poster but stops at the right margin. People are round `AVATAR` photos with the name always shown, since a photo carries no name.
- **Rows snap.** Moving between rows scrolls the list so the row's header sits at the top; Up and Down land on the nearest card; the end of a row stops Right. Posters scrolled off the left fade out before the keyboard.
- **Choosing a person** shows their best-known titles (by vote count, leaving out talk shows and appearances as themselves), with their name as the prompt.
- **Choosing a title** brings it into the Home hero with focus on **Watch**. A title none of our apps carry says **Where to Watch** (or **Rent or Buy**) and hands off to Google TV's search. Back from the hero returns to the same result; Back from a person returns to the search; Back from Search returns to where it was opened.

## Continue Watching

Entries come from the apps (Android's Watch Next), and only the app that wrote an entry can delete it. They're ordered by when they were last watched, in progress and next episodes together, as in Apple's Up Next. Hulu writes times in seconds rather than milliseconds; Telly corrects that. Holding OK on a card opens *Resume in {app}*, the thumbs and *Remove from Continue Watching*. Removing hides the entry on Home, like Apple TV's "Remove from Up Next" (`HiddenWatch`). It returns by itself when the viewer watches it again or the app moves on to another episode. Settings → *Removed from Continue Watching · Show again* brings everything back; the row appears only while something is hidden.

## Watch Later

One row for everything the household meant to watch: titles bookmarked in the hero, then titles from YouTube clips and Instagram Reels (`tools/clips`). Imported titles on our services come first. Cards use the title's landscape artwork. Under the selected card: the service logo and name, "Rent or buy", or "Not on your apps".

- The first card is **Pick Tonight**: one white star on a royal purple gradient (`Tv.pickSurface`), nothing else. Like any card, its name and "Watch trailers" show beneath it when focused.
- Rows run to the screen's left edge, and nothing clips a focused card, so the first card grows without being cut and cards scrolled past show at the edge. Faces still start at the inset.
- OK opens Pick Tonight on that title: its trailer plays first, with the menu set to *Watch Later* so the rest of the row comes up next (decided 2026-12-06; it used to bring the title into the hero). A title with no trailer opens there too: its artwork holds the trailer box, with no progress line, and the rest of Watch Later plays after it (decided 2026-12-07; it used to come into the hero). Trailers are looked up in the title's own language too, and a teaser stands in when there's no trailer, so few titles land here. A title none of our services carries shows **Rent or Buy**, which opens Google TV search for it.
- Clip titles swap the bookmark for **⋯**: *Your Saved Clip* (or *Your Saved Recap*) opens the clip in the YouTube app as a reminder; *Remove from Watch Later* hides it on this TV. Holding OK on a card opens the same menu, with *Watch* and *Trailer* first. Every title's menu also has the thumbs, with *Watched* until we've watched it (see "Like and Dislike").
- *Your Saved Reel* opens Instagram’s player centred on black. Size the player for the full portrait frame and leave `REEL_CHROME` (80 dp) for Instagram’s player controls and attribution. OK pauses or plays. If the embed is unavailable, centre the original post’s 144 dp QR code (`REEL_QR`) with the title and scan instructions.
- The official trailer is the preview; the saved clip only plays when asked for.
- The focused card always sits wholly inside the side margins as the row scrolls.

## Pick Tonight

A screen for choosing what to watch: trailers play one after another, as in the reel Netflix shows after something ends, but opened when we want it and filled from what we choose. Open it by selecting a featured hero title on Home, from Home's Watch Later row, or Apps → Telly → **Pick Tonight** (`PickerActivity`). Its mark is a single star (`ic_pick`), on the card, the Apps tile and beside the page title. A first version, meant to change as we use it.

- **Layout.** The `PAGE` title sits alone at the top inset, leaving the top of the screen calm. The trailer sits in a 496 dp 16:9 box on the right (`PREVIEW`), with the title beside it in the hero's order (logo, metadata, a three-line description, actions) resting on the box's bottom edge. A 3 dp progress line runs under the box. *Up Next* is a row of six-across cards below, with two round icon buttons beside its header — one-shot **Shuffle** and **Filter** — followed by a quiet `LABEL` summary of any active filters. The titles already played sit off to the left, then the playing one (labelled *Now Playing*), then what comes next. The playing card rests at the inset; Left scrolls back to earlier titles. The focused card shows its title with a quiet movie/TV icon and source word beneath it (such as *Saved*, *In Theatres*, or *Trending*). The title's artwork fills the page behind everything at 50%, under a dark shade, and crossfades with each title.
- **Above the title, where it came from**, quietly: a 14 dp mark and a `LABEL` word, no pill. All marks are one colour, at the label's grey: YouTube's play badge and *Saved Clip*, Instagram's camera and *Saved Reel*, a bookmark and *Saved*, or a rising line and *Trending*.
- **One metadata line**: the service mark, a film or TV mark for movie or show, the year, how long it takes, then as many genres as fit whole: "[N] [film] 2024 · 1h 52m · Action · Science Fiction", "[N] [tv] 2019 · 4 Seasons · 43m · Crime" (`Discovery.year`, `Discovery.length`, fetched from TMDB as each title comes up). A genre that doesn't fit is left off rather than cut mid-word. No age rating: it's for choosing between grown-ups, and the line needs the room.
- **Review scores**, when available, are a separate `META` line one `CAPTION_GAP` below the title facts, above the description. The IMDb mark is 12 dp (`IMDB_SCORE_ICON`) and the Rotten Tomatoes audience mark is 14 dp (`AUDIENCE_SCORE_ICON`). Personal builds with official art show the yellow IMDb badge and a red Popcornmeter bucket from 60% or a green bucket below 60%. The built-in marks are a monochrome star and popcorn bucket. Marks sit 4 dp from the number (`SCORE_ICON_GAP`), with `GAP` between scores. Screen readers get the source names. Show either score on its own when that's all we have. The line takes no space when both are missing.
- **Order.** Lists start in their natural order (Watch Later as saved, Trending and Popular by rank; Everything takes turns between them). Pressing **Shuffle** beside *Up Next* shuffles the whole upcoming queue for this visit without interrupting the trailer playing now.
- **The filter menu** opens upward from the Filter icon beside *Up Next* (`TvMenu.show(…, false)`), with *From* (*Everything*, *Watch Later*, *New & Popular*, *In Theatres*, *Coming Soon*), *Show*, *Genres*, and *Reset filters* when narrowed. Active choices show quietly beside the icon.
  - *From*: **Everything** (this week's trending titles, Watch Later and popular titles on our apps, taking turns), **Watch Later**, or **New & Popular** (trending and popular, no Watch Later).
  - *Show*: **Movies & Shows**, **Movies** or **Shows**.
  - *Genres*: several at once (ticks; the menu stays open), from nine groups that fold TMDB's movie and TV names together (Sci-Fi & Fantasy covers "Science Fiction", "Fantasy" and "Sci-Fi & Fantasy"). **Any Genre** clears them. The pill reads "Any Genre", the one genre, or "2 Genres". The list refills when the menu closes.
  - Choices last for the visit. If the trailer playing still fits, it keeps playing; otherwise the first match plays.
  - Menus drop down from the pill, left edges aligned (`TvMenu.show(…, below)`).
  - When the menus change, the Up Next cards slide in afresh (14 dp, `SLOW`, 70 ms apart) and a toast says "Up Next updated", so the change is plain. No count or summary beside the header: the pills already say what's chosen. Confirmations (Not Interested, More Like This) are toasts at the bottom centre, clear of the menus.
  - Menus here don't dim the page: a translucent layer over the playing video makes the TV composite it differently, which flickers.
- **While a trailer loads**, the empty progress line under the box breathes (alpha 0.2 to 0.75), and stops when the picture appears.
- **Up Next** adds the next dozen cards as focus nears the end of the row, so the whole list can be browsed without loading every image at once.
- **Activity log.** Pick Tonight and the hero's bookmark write what we do to `files/signals.jsonl` (`Signals`): trailers shown, finished, skipped or stopped (with how far and how long), saved, removed, not interested, more like this, liked, disliked, unrated and opened, each with the title, kind, genres, service, source and the menus' choices. It stays on the TV; the DUMP broadcast prints a summary.
- **Popular titles** come from TMDB's most popular movies and shows streaming on our services in the US (`Discovery.refreshPool`, about 80 titles with trailers, rebuilt in the background at most daily). They're labelled *Popular* with the rising-line mark. Trailers whose uploaders block embedding are dropped as soon as they fail.
- **Actions:** **Watch** (opens the title in its app), the bookmark, Next, and **⋯**, which opens a menu (`TvMenu`) with *More Like This*, *Watched* (with its thumbs) and *Not Interested*; a title we've already watched gets the thumbs on their own first (see "Like and Dislike").
  - *More Like This* finds up to five similar titles (TMDB recommendations) that are on our apps and have trailers, and puts them right after the current one, labelled "★ Like {title}".
  - *Already Watched* does what *Not Interested* does, but is remembered (and logged) as seen rather than unwanted: the start of a rewatch list.
  - Both can be undone in Settings → *Hidden from Pick Tonight · Show again* (the row appears only while something is hidden). Titles come back to Pick Tonight; those that also left Watch Later stay off it.
  - *Not Interested* plays the next trailer at once, never shows the title in Pick Tonight again, and takes it off Watch Later if it was there. A toast confirms it.
- **Titles we've started** (in Continue Watching) are left out of Pick Tonight.
- The bookmark is filled for anything on Watch Later. On a title that isn't, it saves it (the same list as the hero's bookmark). On one that is, it takes it off: a saved title is unsaved, and a clip or Reel is hidden on this TV, as *Remove from Watch Later* does on Home. OK on an Up Next card plays it. Fast-forward and rewind on the remote skip; play/pause pauses.
- **Nothing is drawn over the player.** YouTube shows its title, a pause button and its logo for about 3 s whenever playback starts, so each trailer warms up muted and hidden for those seconds (`WARM_MS`), then appears with sound. The still holds the box meanwhile. Trailers therefore open a few seconds in, past the studio cards, and move on 6 s before the end, before the credits, release date and YouTube's suggestions. The next trailer warms up while the current one plays, so Next takes about half a second.
- **Idle full-screen (optional, off by default).** When turned on in Settings → Home → *Full-Screen Trailers*, after 12 seconds with no key press while a trailer is playing (and no menu open), the Pick Tonight chrome fades out and the trailer expands edge-to-edge. Any key press brings the interface back without triggering an action; media keys (play/pause, next, previous) work directly, and advancing to the next trailer restores the interface briefly so each title introduces itself.
- Sound is on. Trailers keep the screen awake, and stop after 20 minutes without a key press.

## In Theatres & Coming Soon

Two rows sit below Watch Later on Home (and also appear under *From* in Pick Tonight's Filter menu), refreshed daily from TMDB:

- **In Theatres** (`movie/now_playing`, US): current theatrical releases with landscape artwork, release date captions ("In theatres · Dec 19"), and trailers. Selecting a card opens Pick Tonight on that movie with the rest of *In Theatres* in *Up Next*; bookmarking saves it to Watch Later.
- **Coming Soon**: starts with returning shows the household follows (from Watch Later, Watch History and Continue Watching) that have an upcoming episode or season on TMDB ("New Season · Jan 15"), followed by upcoming US movies (`movie/upcoming`) ranked toward the household's saved and watched genres ("Coming Jan 23"). Selecting any card opens its trailer in Pick Tonight.

## Telly Voice

Pressing the remote's Mic button from any app (via `TellyVoiceService`, registered as the TV's default Assistant) opens a translucent dark-glass bottom bar (`VoiceActivity`). Telly's shiny face stands at the bar's left and rises above it (`Tv.VOICE_FACE_ROOM`, `VOICE_FACE_DROP`): it listens, moving with the live mic level and blinking when it's quiet; thinks while it transcribes, routes or fetches its models; smiles when it found something; and looks sorry when it didn't catch it. The words in the bar say the same thing. It records 16 kHz mono audio from the remote mic, transcribes on-device with Cactus Compute's **Whistle** (16.9 MB), and routes the command using the mode chosen in **Settings → Home → Voice**:

- **Hybrid · Needle → Gemini** *(default)*: routes on-device via a warm **Needle 3** (35.3 MB) server with a cached `--tool-index` and fixed enum schemas, falling back to **Gemini Flash** when Needle's confidence is below 50% (if `GEMINI_API_KEY` is configured at build time).
- **On-device · Whistle + Needle**: 100% offline.
- **Cloud · Whistle + Gemini**: on-device transcription with Gemini Flash routing.

A quiet label on the right of the bar reports which engine answered, total latency, and Needle's confidence so you can compare how each mode feels. Supported commands: opening an installed app, searching a movie/show/person, opening Pick Tonight filtered by source/kind/genre, and opening Watch History, In Theatres, Coming Soon, or Settings.

## Watch History

What this TV has watched, from the watch history Telly keeps (`History`, `Viewing`; see AGENTS.md). Opened from Apps → Telly → **Watch History** (`HistoryActivity`, mark `ic_history`). It isn't on Home.

- **Layout.** The `PAGE` title at the inset, a quiet `LABEL` hint at the top right ("Press OK for each viewing"), then a row per month, newest first. Each month's `HEADER` carries its total in `DETAIL` ("December · 16 h"); another year adds the year ("October 2025").
- **A card is a title that month**, not a viewing: a binge is one card ("Abbott Elementary", "6 episodes · Dec 3"). All of a month's YouTube is one card ("1 video · 3 Shorts"), and each app's viewing we couldn't name is one card ("2 viewings, not named"), so nothing watched is hidden.
- **Cards are portrait posters**, as in Search (`POSTER`, artwork only, lift 1.08, no ring). Posters come from TMDB by title, looked up once and remembered; without one, the app's own art, else the title typeset. YouTube and unnamed cards show the app's TV banner (its Home tile art) across the card, on the banner's own top and bottom colours so the card reads as one. A title left partway shows the inset progress bar over a short shade, as Continue Watching cards do. Beneath the focused card: its name, then the service mark and what was watched with the date.
- **Rows** run to the screen's left edge with faces starting at the inset. The focused card keeps a poster's width clear of the right margin, so its caption fits whole and the next card peeks. Up and Down move to the nearest card in the next month; the page scrolls a month at a time so the month's header sits at the top.
- **OK opens a quick look** in a side panel at the right (`SHEET` 380 dp, solid `SHEET_FILL` over a `SHEET_SCRIM` dim, so the page doesn't read through): progress, what's next and marks come from the title's whole history across months, not just the card's month. TMDB answers come from one shared lookup (`TitleLookup`, also used for the page's posters, so both describe the same title), kept 12 hours, misses for 30 minutes, on its own threads; details arrive first, the cast after. The page's hint reads "Press OK for details". enough to glance at a title and move on to the next, built to take more later (a detailed rating). Left or Back closes it. From the top:
  - **Head:** the poster (110 dp wide, 2:3, rounded), and beside it the title (`HEADER`, two lines), year · seasons · first genre, the service we watch it on with its mark ("On Hulu · also on Netflix" when TMDB lists another of our apps first), and where it came from ("Picked in Pick Tonight", "Opened from Home", "Opened from Watch History": the latest viewing, when it started in an app within 10 minutes of Telly opening that same title there, as the app named it; unnamed viewings are never tagged; a binge carries it). The poster the page already has shows at once; TMDB fills the rest a moment later.
  - **Review scores** use the same `META` line as Pick Tonight, one `CAPTION_GAP` below the year and genre and above the service. The two screens share saved scores by TMDB media type and ID.
  - **Buttons**, in the column beside the poster under the facts, ordered by how likely we are to press them (decided 2026-12-06): the main one on its own line ("Resume S1 E3", "Play S1 E4", "Resume", "Watch", or "Open {app}"), which opens the title in the app we watch it on; then 👍 and 👎 (glass circles like the other buttons, the chosen one filled) rating the whole show or film, with "Rate the show" beside them ("Liked it" in white once rated; focused, the words say what the thumb does: "Liked it", "Clear your like"). Seasons are rated on the progress page. No trailer: for something we've watched it's rarely wanted. Focus starts on the main button. Left and Right move along a line, Up and Down between the lines; Left off the first closes the panel.
  - **News** (`ROW`), only when there is some: "Season 2 is out on Netflix", "S2 E5 arrives Dec 11", "All caught up", "You've seen it all" (`TitleFacts`). The button already says which episode is next.
  - **The story** (three lines, `DETAIL`).
  - **The cast as faces:** up to ten round photos (40 dp, a white ring on focus) with first names, in a row that scrolls sideways. OK opens Search on that person's titles (`HomeActivity.person`; Search waits until it knows the installed apps, so titles sort into On Your Apps correctly, and doesn't keep the name as a recent search). Back from there returns to Watch History with the panel open again.
  - **Progress**, one row with a chevron: a show's latest season as episode dots (`EpisodeDots`: filled watched, half partway, outline not yet; 85% counts as watched, since apps often stop reporting before the credits) over "Season 23 · 1 of 7 watched · 3 viewings", or "Season 23 · 1 of 7 · seasons 1–22 watched" when every earlier season is watched; a film's "Finished" or "Watched 62%"; otherwise the viewings and time.
  - **The progress page** (OK on Progress, in the same panel; Left or Back returns to Progress; the title stays pinned at the top while the seasons scroll): every season TMDB knows, one line each: "Season 12" over "2015 · 24 episodes" (or "Coming 2027") on the left; on the right our rating as a small filled thumb when there is one, then a check when it's watched or "1 of 7" when we're partway (decided 2026-12-06: no dots or bars; a long show is mostly whole seasons, and the room is better spent on facts), starting on the latest one we watched, then the viewings (`LABEL` heading). OK on a season opens its menu: the thumbs first (rate this season), then marks for what we watched before Telly could see (decided 2026-12-06; never offered for a season that isn't out, and a mark on an airing season covers only what's aired): "Watched all of season 5", "Watched seasons 1–5" (one press for a long show we've caught up on), or "Unmark season 5". A mark is one history line per season (`History.markSeasons`, `whole_season`), with no viewing time: it fills the season and moves what's next on, but never counts as time watched in the Telly Awards. Marks belong to the show's whole story: they never make or reorder a month's card, and Unmark takes one back.
  - **More Like This**, a row with a chevron under Progress (a deliberate step, so not a button up top): Pick Tonight opens playing trailers of similar titles, marked "Like {title}".
  - **Remove from Watch History**, the last row: "3 viewings in December" under it. OK asks once ("Remove 3 viewings" or Keep), then takes that card's viewings out and closes the panel. One viewing at a time is removed from the progress page's list.
  - App and YouTube cards have no poster, cast, rating or More Like This: "Open {app}", then their viewings listed right in the panel.
  - **Moving:** Up and Down go one line at a time in reading order (main button, rating, cast, each row), routed explicitly so focus never jumps; Left and Right move along a line, and Left off its first closes the panel.
- **OK on a viewing** offers *Remove from Watch History* (`TvMenu`) for one that's wrong. A toast confirms it, and the page rebuilds when the panel closes. A removal is a line added to the history, never an edit.
- With nothing yet: "Nothing yet. Shows, films and videos watched on this TV appear here a minute after they end."

## Test mode

While an agent tests on the TV (`TestMode`, switched over adb; see AGENTS.md), Telly's trailers play muted and a pill sits in the bottom-right corner, in the margin TV screens keep clear: a 6 dp red dot (`Tv.TESTING_DOT`) and "Telly is being tested" in the label style, on a dark rounded fill (`Tv.TESTING_FILL`), 14 dp from the right edge and 10 dp from the bottom. It's drawn by the Home Button helper as an accessibility overlay, so it shows over other apps too, and it never takes focus or touches. Still, not animated: it can stay up for two hours over video, and a moving dot would redraw every frame. It goes when test mode is switched off or runs out after two hours.

## Like and Dislike

Our opinion of a show or film we've watched, one mark per title, for Personal picks (`Taste`). A rating is about the title itself, never the pick or its trailer (decided 2026-12-06): reacting to a trailer is Save, More Like This and Not Interested.

- **One row, two thumbs** (`TvMenu.Item.thumbs`, icons `ic_thumb_up`/`ic_thumb_down` and their `_filled` forms). Words on the left, the thumbs on the right; Left and Right move between them, Up and Down leave the row. The menu keeps its usual 220 dp, so the words stay short. The title's mark is the filled thumb.
- **Watched titles** (Continue Watching, Watch History's season rows, and Pick Tonight or Home when Watch History or Continue Watching already has the title): the thumbs stand alone. The words say what we thought ("Liked it", "Didn't like it", or "How was it?") in label grey, and turn white to say what the focused thumb does ("Liked it", "Didn't like it", or "Clear your like" on the filled one). Choosing the filled thumb clears it.
- **Unwatched titles** (Pick Tonight's **⋯**, the hero's and Watch Later's menu): the thumbs come with **Watched** (it was "Already Watched"; shortened 2026-12-06 so the menu needn't widen). The word is a choice of its own (seen, no opinion); focusing a thumb changes it to "Liked it" or "Didn't like it". Any of the three marks the title watched and takes it out of Pick Tonight and Watch Later.
- **Shows are rated by season** where we know it (decided 2026-12-06: seasons of one show can differ a lot): each viewing in Watch History rates its season, and so does a Continue Watching card. The menu's heading names it ("Trinity · Season 1") and the toast too ("Liked Trinity, season 1"). Never per episode. Pick Tonight and Home have no season, so there the mark is for the whole show; Personal picks can roll the seasons up. YouTube and app time have no thumbs.
- A toast confirms: "Liked {title}", "Disliked {title}", "Cleared your rating", or "Marked {title} as watched · liked". Titles match by name, so a mark shows everywhere. A mark never hides anything; Not Interested stays separate. Each change is logged to `signals.jsonl`.

## The Telly Awards

Each month's watching, presented as an awards night (`MonthActivity`, numbers from `MonthStats`, pieces in `Curtain`, `DriftWall` and `AwardsArt`). Polished and artwork-led like the rest of Telly, and useful as well as fun: the month's plain numbers and what we watched most come straight after the opening; the awards dress-up is the curtain and the gold lettering. There are no nominees or winners: we decided (2026-12-06) that picking a "best" was ceremony for its own sake. Opened from the first card in each month's row of Watch History: a small curtained stage with "THE TELLY / AWARDS / DECEMBER" in gold, captioned "The Telly Awards" and "December · 17 h".

- **Only real viewing.** A title is in the awards only if it was really watched: at least 10 minutes, and at least 40% of a film or half an episode (or finished). Trailers, five-minute starts and tests never appear. Every minute still counts toward the hours.
- **The curtain.** Red velvet drawn in code (folds lit along their crests, darker at the top and floor) under a scalloped valance with a gold hem. While shut it carries the wordmark: "THE", "TELLY AWARDS" in Limelight with a gold gradient, a gold rule, and the month. It opens while the nominees are gathered from TMDB ("Gathering the nominees…", then "Press OK to raise the curtain"). OK parts the panels slowly: a beat while the words fade, then 2.6 s, gathering speed and easing to a stop. At the end it falls again with "To be continued" (this month) or "See you in January", and OK leaves.
- **Moving.** Right or OK moves on. Left goes back; Left on the first card closes the curtain. Page dots are centred at the bottom. Cards slip away the way you're going while the next settles in. The OK that opened the screen doesn't count inside it.
- **Every card says one line, as a host would.** A full sentence in Limelight (`LINE`, 44) with its fact in solid gold: "**17 hours** on the sofa." "**Ten episodes** in nineteen hours." "December felt like **a month in love**." Beneath it one warm sentence in `ASIDE` (17): what it means, a little playful ("Sleep happened somewhere in there."). Small numbers are said in words ("five nights", "ten episodes"); times and durations stay in figures.
- **One accent: gold.** The awards' world is the curtain's red, gold and deep ink; every highlight on a card is gold, everything else white at its type's opacity. No teal, no chart palettes. Gold is never used faint over the dark (it turns muddy): a ring or solid, not a tint.
- **No dashboard charts.** No bar or bubble charts: show a winner as a winner (a crown), genres as words, nights on a calendar.
- **No labels above headings, and no big-number-small-caption blocks.** They made the first version read like a slide deck. The numbers live inside the sentences; the count-up runs inside the line. The gold gradient belongs to the curtain's wordmark and the credits' heading only; elsewhere gold is solid.
- **Every card is one full-screen idea that moves.** What works (the drifting wall, the credits) is content filling the screen and arriving with motion; text laid out like a slide doesn't. Each card plays its entrance when it appears and is still when animations are off. Numbers carry the information; the picture makes it worth watching.
- **The cards, in order** (a card with nothing to say is left out):
  1. *Everything we watched:* posters of every title in three tilted rows drifting slowly in opposite directions (22 dp a second), over a dark floor. "**Four shows** kept us company." / "17 hours across five nights, plus 3 videos and 7 Shorts on YouTube we won't talk about."
  2. *Time:* "**17 hours** on the sofa.", the number counting up inside the line; "About as long as flying from LA to New York 3 times." (the comparison nearest a whole number from 2 to 12); "This weekend, shows and films took about a fifth of our waking hours." (shows and films only, against 16 waking hours a day, an assumption; a night runs to 4 am; the share in gentle words, never a percentage). The month's posters drift faintly behind. Beside it the day as a 24-hour ring (`AwardsArt.ClockRing`), midnight at the top, each hour a thin round-capped dash in white, brighter the more we watched in it, the prime two hours in gold, sweeping round as it appears, with "PRIME TIME · 7 to 9 pm" in the middle.
  3. *Nights:* "**Five nights** in front of the TV." / "Friday the 4th was the big one: 5 h 14 min, mostly The Remarried Empress." / "On an average night, 3 h 25 min." Beside it the month as a calendar: each night we watched ringed in gold with a gold number, the busiest solid gold with dark ink, other days faint and days still to come outlined, popping in one after another.
  4. *Top five:* "The ones we **couldn't stop** watching." Each poster with its rank as a tall outlined number behind it (the first in gold), revealed from the last up to the first, with time and episodes beneath; over the first's backdrop. Five fill the width from the inset; fewer sit centred.
  5. *The binge:* "**Ten episodes** in nineteen hours." / "The Remarried Empress, Friday 7:15 pm to Saturday 2:36 pm. Sleep happened somewhere in there." Then a timeline (`AwardsArt.BingeLine`) with the night hours shaded and labelled "overnight", each episode a white pill ("E1"…) at least wide enough for its label, sliding into its real time slot one after another; other binges in a quieter line after it.
  6. *The cast:* "December, starring **Shin Min-a**." Polaroids drop onto the table in turn and settle at a slight tilt: the lead's large ("Leading role · as Navier · The Remarried Empress"), then up to five more from what else we watched, noting anyone "in 2 of our shows".
  7. *The mood:* "December felt like **a month in love**." / "Romance ran through most of what we watched." Then the genres as words on one baseline: the mood's own genre first in `TITLE` and gold, then up to three more in `ASIDE`, separated by spaced dots. No chart. Keyword tags add genres TMDB's list can't say (series have no Romance genre). Drama counts half for naming the mood.
  8. *Late night:* under a starry sky with a crescent moon (`AwardsArt.NightSky`): "Our **late night** favorites." / "What we put on after 11, when we should have been asleep." The titles with at least 20 minutes between 11 pm and 4 am as posters (larger when there are only one or two) with "2 h 6 min after 11 pm", and a clock (`AwardsArt.NightClock`) whose hands sweep from 11 pm to our latest finish, "1:09 am · our latest, on Friday night" beneath (the title is already on its poster).
  9. *Where we watched:* "**Disney+** had us most of the month." centred, then the favourite app's TV banner centre stage (250 dp wide) with a gold crown (`ic_crown`) set on it, its time in `TITLE` and "About half of our watching" beneath (the share in words), and the runners-up as smaller banners in a row with their times. The tile settles in, then the crown drops onto it with a little bounce, then the runners-up appear. Apps with under 10 minutes or 2% of the month are left out.
  10. *Credits:* rolling slowly up a black screen: the wordmark, then Series, Films, Starring, Binges, Watched on, Also on YouTube, "Filmed on location: Our sofa" and the running time. Right skips to the end; the curtain falls.

## Changing Home: the app menu and Move

- **Hold OK on any app**, on Home or the Apps page, to open a tvOS-style menu (`TvMenu`). It shows the app's name, then *Move*, *Remove from Home* and *App Info*, or *Add to Home* and *App Info*. It opens beside the tile, or under a wide row, and dims the page slightly. Back, Left or Right closes it.
- **Move works in place.** The tile lifts and wiggles. The arrows move it (Up and Down move a whole row on the Apps page), and OK or Back puts it down. A hint at the top centre says how.
- **Confirm every change with a toast** at the top centre ("Added Hulu to Home"). Never use Android's system toast.
- **Focus stays where the person is working.** After Add to Home, focus stays at the same place in More Apps so several apps can be added in a row. After Remove, it lands on the neighbour that took the app's place.
- **The first edit makes Home the person's own list** (`HomeApps`). Until then it follows the apps this TV uses. After that, nothing joins Home unless they add it. Settings → Home Apps → *Reset to Most Used* switches back.

## Ambient

When nobody has pressed a key for 3 minutes, Home gives way to the ambient screen (`Ambient`), and **the TV becomes a painting**. A work from The Met fills the whole screen, centred, and hangs still for 40 seconds. It doesn't pan: a slow pan on a 1080p interface scaled to 4K either shimmers or steps. For the first 10 seconds of each work, its gallery label (title in `CARD_TITLE`, artist and date in `DETAIL`, "The Metropolitan Museum of Art" in `LABEL`) and the time with date and weather (both units, local first, set off from the date by a line: "Monday 7 December | 55°F / 13°C clear") show on a soft bottom shade, then fade so only the painting remains. Works crossfade. From 10 pm to 6 am everything dims.

- Only landscape-shaped works (wider than about 1.15 : 1) are used. Portraits would show as a band across the middle, so they're left out rather than cropped.
- Frame edges, unpainted canvas and print margins are trimmed, so nothing but the image fills the TV.
- Titles show the work's own name. A print's series name is dropped.
- The first key press only wakes the screen and returns focus to exactly where it was.
- While ambient shows, Telly keeps the screen on instead of Google's screensaver, until the TV's own sleep timer (Settings → sleep). Then it lets go, so the TV sleeps as set.
- Works come from a hand-picked list bundled in the app (see `tools/met/README.md`), never from random picks.

## Art and content

- Use title logos over typeset text, real brand marks over text labels, and 16:9 textless backdrops at 1080p or better.
- Don't use dot-matrix art, poster-derived muddy backgrounds, or low-resolution art stretched large.
- Mix recommendations across services rather than letting one app dominate.

## Done means checked on the TV

A UI change is finished only after it has been seen on the onn. Follow the steps in [`AGENTS.md`](AGENTS.md) and the [`tv-check`](.claude/skills/tv-check/SKILL.md) skill. For each change, check: Home at rest, the hero with focus on Watch and then on a round button, at least three different titles (including a long description and one without a logo), the open Continue Watching row, the Apps page (top and scrolled), the app menu, Move on Home and on the Apps page, Settings, Search (before typing, results with a focused poster, a person, a title chosen into the hero and Back), and the ambient screen (leave the remote alone for 3 minutes). Compare against the rules above.
