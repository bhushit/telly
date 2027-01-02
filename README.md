<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/screenshots/telly-word-dark.svg">
    <img src="docs/screenshots/telly-word-light.svg" alt="telly. The two l's are eyes, which look around and blink, with a smile below." width="560">
  </picture>
</p>

<p align="center">
  <b>The biggest screen in your home, made yours.</b><br>
  A home screen for Android TV and Google TV that gets you to something worth watching, wherever it streams, and puts the rest of the screen to good use.
</p>

![Telly's Home: a full-screen title from this week's picks, with Watch and Save, above the row of apps](docs/screenshots/home.jpg)

The TV is the biggest screen in most homes, and its home screen gets the least care. The one it ships with is built to sell: sponsored rows, apps you never asked for, and every service nudging you toward its own shows. Finding something to watch takes longer than it should.

Telly replaces it with a home screen that works for you. It runs on any Android TV or Google TV device, was built on an onn 4K Pro, and borrows its look and manners from the Apple TV app: full-screen artwork, one quiet row of your apps, and rows you can read from the sofa.

Telly started inside [CleanYourTV](https://github.com/Gathin23/cleanyourtv), the open-source project that strips the ads and bloatware from Android TVs, and builds on its research. If your TV still needs cleaning up, start there.

## Why Telly

- **It's neutral.** Every streaming app promotes its own catalogue. Telly works for none of them: its picks are what people are watching across the internet this week, filtered to the services you actually have.
- **It answers "where can I watch this?"** Heard about a show? Search tells you which of your apps has it, whether it's included or only to rent or buy, and when it's on a service you don't pay for.
- **It gets you watching sooner.** What you're in the middle of, what you saved for later and the apps you use are all on one screen, in the order you'd reach for them.
- **It's more than a menu.** When nothing's playing, the screen becomes a painting from The Met's collection, with the time and the weather.
- **It's yours.** Open source, one small app with no dependencies, and designed to be changed.

## Where it's going

Watching is only part of what a screen this size can do. Telly is meant to grow into the home screen for the rest of it too: films from more sources, more scenery and art, and small apps of its own for things like music and the news, showing what you want to see, the way you want to see it. None of that is built yet. The ideas, and what we know about each, are in [`docs/IDEAS.md`](docs/IDEAS.md).

## What it does

- **A hero of this week's picks.** Trending movies and series from [TMDB](https://www.themoviedb.org), filtered to the streaming services you actually have, with title logos, ratings and timely badges like "New Episode Friday". **Watch** opens the title in its app, and **Save** adds it to Watch Later. Select the title itself to see its trailer in Pick Tonight.
- **Pick Tonight.** Trailers play one after another, like the reel a streaming app shows when something ends, but filled from what you choose: Watch Later, New & Popular, In Theatres or Coming Soon, narrowed to movies or shows and by genre. Save a title, skip it, or shuffle what's up next. Trailers can fill the screen when you leave the remote alone (off by default).
- **In Theatres and Coming Soon.** Two rows on Home, refreshed daily from TMDB: what's playing in US cinemas, and what's on the way, starting with new seasons and episodes of shows you follow, then upcoming films ranked toward what you like.
- **Continue Watching** from the apps that publish it (Android's Watch Next), most recently watched first. Hold OK on a card to resume it or remove it from Home.
- **Watch Later** for titles you've saved, plus films and series identified from YouTube clips or sent by Muse from your Instagram saves. A Mac at home checks the titles and where they stream ([`tools/clips`](tools/clips/README.md)).
- **Search** across services, in the Apple TV app's layout: an alphabetical keyboard, voice typing, live results split into *On Your Apps* and *Not on Your Apps*, and people with their best-known titles.
- **Your apps, your way.** An Apps page with everything installed. Hold OK on any app to add it to Home, remove it or move it in place.
- **The TV as a painting.** After a few minutes idle, Telly fills the screen with a work from The Met's open-access collection, with the time and the weather (in °F and °C) shown for the first few seconds.
- **Telly Voice** (new, optional). Press the remote's Mic button from any app and Telly's face pops up to listen. Say what you want: "open Netflix", "find Dune", "comedy trailers from Watch Later". Your speech becomes text on the TV with Cactus Compute's small Whistle model. Settings → Home → Voice chooses who works out the command: Needle 3, also on the TV; Gemini; or Needle 3 with Gemini's help when it isn't sure (the default, and Gemini needs your own key). Making the Mic button open Telly is a one-time setup step; Settings → TV → Voice Button shows whether it's on.
- **Telly as Home, without breaking Google TV.** The Home button opens Telly, while Google's launcher stays installed underneath, so voice search and the remote's app buttons keep working.

| Search | Apps |
|---|---|
| ![Search for "dune": an alphabetical keyboard on the left, poster results on the right, the focused poster captioned "Dune: Prophecy · HBO Max"](docs/screenshots/search.jpg) | ![The Apps page: On Home in Home's order, then More Apps ending with Get More Apps](docs/screenshots/apps.jpg) |
| **Ambient** | **Settings** |
| ![The ambient screen: a full-screen painting from The Met, with its title, the time and the weather](docs/screenshots/ambient.jpg) | ![Settings: Telly's face on the left, grouped rows on the right, including Voice and Full-Screen Trailers](docs/screenshots/settings.jpg) |

## Set it up

You don't need to know adb or Android builds. As with [CleanYourTV](https://github.com/Gathin23/cleanyourtv), a coding agent on your computer does the setup. You flip a switch on the TV and paste a prompt. Then you answer a few questions while the agent builds Telly, installs it, and checks each step on your TV.

**You'll need:**

- An Android TV or Google TV device on Android 8 or later. Telly is developed on an onn 4K Pro (Google TV 14).
- A computer on the same Wi-Fi, with a coding agent that can run commands, such as [Claude Code](https://claude.com/claude-code), [Codex](https://github.com/openai/codex) or [Gemini CLI](https://github.com/google-gemini/gemini-cli). The agent installs the build tools if they're missing, after asking you.
- A free [TMDB API read access token](https://developer.themoviedb.org/docs/getting-started) for picks, search and artwork. Without one, Telly still works as a launcher.

Recommendations and availability are US-only for now.

| Step | What to do |
|---|---|
| **1. On the TV** | Turn on developer options. Go to Settings → System → About and press OK on **Android TV OS build** seven times (on older Android TV, Settings → Device Preferences → About → **Build**). Then in Developer options, turn on **USB debugging**, plus **Network debugging** or **Wireless debugging** if your TV has either. |
| **2. On your computer** | Run `git clone https://github.com/bhushit/telly`, open the folder in your agent, and paste in [`PROMPT.md`](PROMPT.md). |
| **3. Follow along** | Accept "Allow debugging?" on the TV when the agent says to. Paste your TMDB token into the file the agent sets up, so it never goes into the chat, and answer its questions. |
| **4. Turn debugging off** | Once Telly works, go back to Developer options and turn **USB debugging**, **Network debugging** and **Wireless debugging** off. Telly keeps working, and your TV stops accepting debugging connections from the network. |

Leave debugging off. Some later jobs need it on for a few minutes: updating Telly, turning the Home button back on after Telly was force-stopped, or removing Telly. Turn it on, ask your agent, then turn it off again.

Telly is sideloaded. There's no store listing, no account and no tracking.

### How Telly becomes Home

On Google TV, the stock launcher can't simply be replaced. While it's enabled it always wins, and disabling it breaks voice search, the remote's settings button and more. So Telly keeps it, and adds a small accessibility helper (`HomeRedirect`) that watches for Google's home screen and opens Telly in its place. It never filters keys and never reads the screen. To turn it off, use Telly's Settings → Home Button, or Android Settings → Accessibility.

### Removing Telly

With debugging on, run `adb -s $TV uninstall dev.couch.home`. Google TV's own home screen comes straight back. Telly changes nothing else on the TV. Then turn debugging off again.

### Doing it by hand

<details>
<summary>The commands the agent runs, if you'd rather run them yourself</summary>

<br>

You'll need JDK 17 and the Android SDK (platform 34). Settings are read from the environment at build time. Put them in `~/.config/telly/env`:

```sh
TMDB_READ_ACCESS_TOKEN=eyJ...                           # for picks, search and artwork
TELLY_CLIPS_URL=http://your-mac.local:8787/clips.json   # optional: the Watch Later feed from tools/clips
TELLY_MDBLIST_API_KEY=...                               # optional: IMDb and Rotten Tomatoes audience scores
TELLY_GEMINI_API_KEY=...                                # optional: Gemini help for Telly Voice
```

For review scores, get a free personal [MDBList API key](https://mdblist.com/preferences/#api) and rebuild. Telly looks up the movie or show you're viewing in Pick Tonight or the Watch History quick look. It keeps scores on the TV and refreshes them when you revisit a title after 10 days.

To try a change on the TV without replacing the Telly you use every day, build with `TELLY_TRYOUT=face` (any short word). That installs a second app, "Telly try-out", with the app id `dev.couch.home.face`. It leaves the system's voice-search intents to the everyday app; to try its voice bar from the remote, make it the Assistant (`adb shell cmd role add-role-holder android.app.role.ASSISTANT dev.couch.home.face`, and back with `dev.couch.home`). Test mode is per app, so turn it on in the try-out too (`-n dev.couch.home.face/dev.couch.home.DumpReceiver`).

For a personal build with official rating marks, set `TELLY_SCORE_MARKS_DIR` to a dedicated asset directory. Put `imdb.png`, `popcorn-hot.png`, and `popcorn-stale.png` in its `score_marks/` subdirectory. See [NOTICE.md](NOTICE.md) for the artwork sources.

Build, connect to the TV and install:

```sh
set -a; source ~/.config/telly/env; set +a
./gradlew testDebugUnitTest assembleRelease

export TV=192.168.1.50:5555          # your TV's address
adb connect $TV
adb -s $TV install -r app/build/outputs/apk/release/app-release.apk
```

Release builds are signed with the debug key, since Telly is sideloaded rather than published.

Grant Telly what it needs, once:

```sh
# Which apps you use most, to fill Home before you arrange it
adb -s $TV shell appops set dev.couch.home GET_USAGE_STATS allow

# What's playing in other apps (titles only, from their media sessions; notifications are never read)
adb -s $TV shell cmd notification allow_listener dev.couch.home/dev.couch.home.NowPlayingListener

# Make the Home button open Telly, keeping any other accessibility services you use
adb -s $TV shell 'h=dev.couch.home/dev.couch.home.HomeRedirect; cur=$(settings get secure enabled_accessibility_services); case "$cur" in *$h*) ;; null|"") settings put secure enabled_accessibility_services $h ;; *) settings put secure enabled_accessibility_services "$cur:$h" ;; esac; settings put secure accessibility_enabled 1'

# Optional: make the remote's Mic button open Telly Voice instead of Google Assistant
adb -s $TV shell cmd role add-role-holder android.app.role.ASSISTANT dev.couch.home
```

To give the Mic button back to Google Assistant, run the same command with `com.google.android.katniss`. Telly asks for the microphone the first time you use Telly Voice.

Continue Watching and local weather each have an **Allow** row in Telly's Settings. Force-stopping Telly turns the Home helper off, because Android does this to any accessibility service. If that happens, run the last command again.

When you're done, `adb disconnect` and turn debugging off on the TV.

</details>

## How it fits together

```
app/                 the launcher (Java, no XML layouts, no dependencies)
tools/clips/         a job for a Mac at home: saved YouTube and Instagram clips → Watch Later feed
tools/met/           builds the bundled set of paintings for the ambient screen
design/telly/        Telly's face, flat and shiny, and the earlier characters
design/reference/    measurements of the Apple TV app screens Telly borrows from
docs/                ideas, gaps against other launchers, early notes, screenshots
DESIGN.md            the design rules: type ladder, layout grid, focus and motion
AGENTS.md            how to work on Telly, for people and coding agents alike
PROMPT.md            the prompt that has a coding agent set Telly up on your TV
```

The TV app stays thin on purpose. Anything heavy (identifying clips, curating art) runs on a Mac at home or a server, and the TV pulls the finished result.

## Privacy

Telly keeps its viewing history on the TV, where it reads Watch Next, app usage and what other apps report is playing. Its network requests go to TMDB (titles and artwork), themoviedb.org (where a title streams), Open-Meteo (weather, sent only an approximate position rounded to about 10 km), YouTube (trailers), Instagram (when you open a saved Reel), and your own Mac if you set up Watch Later from clips. If you enable review scores, Telly sends the title's TMDB ID and media type to MDBList to look up its scores. Telly Voice turns speech into text on the TV; the first time you use it, it downloads its speech and command models from Hugging Face. If you build with a Gemini key, the text of what you said (never the audio) goes to Google's Gemini API when Telly isn't sure what you meant, or every time in Cloud mode.

## Design

Telly's rules are in [`DESIGN.md`](DESIGN.md), and every value in it is a token in [`Tv.java`](app/src/main/java/dev/couch/home/Tv.java). In short: borrow from Apple first, one left edge, three weights of type, focus that changes colour or depth but never spills out of its row, and nothing that pops or snaps.

Meet [Telly](design/telly/README.md), the little TV in the icon.

## Contributing

Issues and pull requests are welcome. Before changing a screen, read [`DESIGN.md`](DESIGN.md) and check the change on a real TV: [`AGENTS.md`](AGENTS.md) explains how, including the [`tv-check`](.claude/skills/tv-check/SKILL.md) routine coding agents follow. Ideas we've discussed but not built are in [`docs/IDEAS.md`](docs/IDEAS.md). To add a streaming service, add an entry to [`Service.java`](app/src/main/java/dev/couch/home/Service.java): it explains what each service needs.

## Credits and licence

Telly is MIT-licensed. Data comes from TMDB and JustWatch, art from The Met's open-access collection, weather from Open-Meteo, and Telly Voice runs on Cactus Compute's Cactus, Whistle and Needle 3. Full credits, font and software licences and trademark notes are in [`NOTICE.md`](NOTICE.md). Telly isn't affiliated with Google, Apple or any streaming service.
