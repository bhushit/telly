<p align="center">
  <img src="docs/screenshots/banner.png" alt="Telly" width="560">
</p>

<p align="center">
  <b>A calm, Apple TV–style home screen for Google TV.</b><br>
  Your apps, what you're watching, and what's worth watching tonight, with artwork in place of ads.
</p>

![Telly's Home: a full-screen title from this week's picks, with Watch, Trailer and Save, above the row of apps](docs/screenshots/home.jpg)

Telly replaces the Google TV home screen with one that borrows its look and manners from the Apple TV app: full-screen artwork, one quiet row of your apps, rows you can actually read from the sofa, and focus that moves without a single flash. It runs on any Android TV or Google TV device, and was built on an onn 4K Pro.

It's a personal project, sideloaded with adb, with no store listing, no account and no tracking.

## What it does

- **A hero of this week's picks.** Trending movies and series from [TMDB](https://www.themoviedb.org), filtered to the streaming services you actually have, with title logos, ratings and timely badges like "New Episode Friday". **Watch** opens the title in its app; **Trailer** plays the official trailer; **Save** adds it to Watch Later.
- **Continue Watching** from the apps that publish it (Android's Watch Next), most recently watched first. Hold OK on a card to resume it or remove it from Home.
- **Watch Later** for titles you've saved, plus titles from YouTube clips you saved to a playlist. An agent on a Mac at home works out which film each clip is about ([`tools/clips`](tools/clips/README.md)).
- **Search** across services, in the Apple TV app's layout: an alphabetical keyboard, voice typing, live results split into *On Your Apps* and *Not on Your Apps*, and people with their best-known titles.
- **Your apps, your way.** An Apps page with everything installed. Hold OK on any app to add it to Home, remove it or move it in place.
- **The TV as a painting.** After a few minutes idle, Telly fills the screen with a work from The Met's open-access collection, slowly panning across it, with the time and weather shown for the first few seconds.
- **Telly as Home, without breaking Google TV.** The Home button opens Telly, while Google's launcher stays installed underneath, so voice search and the remote's app buttons keep working.

| Search | Apps |
|---|---|
| ![Search for "dune": an alphabetical keyboard on the left, poster results on the right, the focused poster captioned "Dune: Prophecy · HBO Max"](docs/screenshots/search.jpg) | ![The Apps page: On Home in Home's order, then More Apps ending with Get More Apps](docs/screenshots/apps.jpg) |
| **Ambient** | **Settings** |
| ![The ambient screen: a full-screen painting from The Met, with its title, the time and the weather](docs/screenshots/ambient.jpg) | ![Settings: Telly on the left, grouped rows on the right](docs/screenshots/settings.jpg) |

## Requirements

- An Android TV or Google TV device running Android 8 or later, with [wireless debugging](https://developer.android.com/training/tv/start/hardware#adb) on. Telly is developed on an onn 4K Pro (Google TV 14).
- JDK 17 and the Android SDK (Android Studio, or the command-line tools).
- A free [TMDB API read access token](https://developer.themoviedb.org/docs/getting-started). Without it Telly still works as a launcher, with no recommendations.
- Recommendations and availability are US-only for now.

## Build and install

Settings are read from the environment at build time. A convenient place for them is `~/.config/telly/env`:

```sh
TMDB_READ_ACCESS_TOKEN=eyJ...                       # required for recommendations
TELLY_CLIPS_URL=http://your-mac.local:8787/clips.json   # optional: the Watch Later feed from tools/clips
```

Then build, connect to the TV and install:

```sh
set -a; source ~/.config/telly/env; set +a
./gradlew testDebugUnitTest assembleRelease

export TV=192.168.1.50:5555          # your TV's address, from its wireless debugging screen
adb connect $TV
adb -s $TV install -r app/build/outputs/apk/release/app-release.apk
```

Release builds are signed with the debug key, since Telly is sideloaded rather than published.

### One-time setup on the TV

Continue Watching and local weather each have an **Allow** row in Telly's Settings. The rest is granted over adb, once:

```sh
# Which apps you use most, to fill Home before you arrange it
adb -s $TV shell appops set dev.couch.home GET_USAGE_STATS allow

# What's playing in other apps (titles only, from their media sessions; notifications are never read)
adb -s $TV shell cmd notification allow_listener dev.couch.home/dev.couch.home.NowPlayingListener

# Make the Home button open Telly
adb -s $TV shell 'settings put secure enabled_accessibility_services dev.couch.home/dev.couch.home.HomeRedirect; settings put secure accessibility_enabled 1'
```

**How Telly becomes Home.** On Google TV the stock launcher can't simply be replaced: while it's enabled it always wins, and disabling it breaks voice search, the remote's settings button and more. So Telly keeps it and adds a small accessibility helper (`HomeRedirect`) that watches for Google's home screen and opens Telly in its place. It never filters keys and never reads the screen. To turn it off, use Android Settings → Accessibility, or Telly's Settings → Home Button.

Force-stopping Telly turns the helper off (Android does this to any accessibility service). Run the last command again if that happens.

## How it fits together

```
app/                 the launcher (Java, no XML layouts, no dependencies)
tools/clips/         a job for a Mac at home: saved YouTube clips → Watch Later feed
tools/met/           builds the bundled set of paintings for the ambient screen
design/telly/        Telly's character art, how it was made, and the scripts that cut it out
design/reference/    measurements of the Apple TV app screens Telly borrows from
docs/                ideas, gaps against other launchers, early notes, screenshots
DESIGN.md            the design rules: type ladder, layout grid, focus and motion
AGENTS.md            how to work on Telly, for people and coding agents alike
```

The TV app stays thin on purpose. Anything heavy (identifying clips, curating art) runs on a Mac at home or a server, and the TV pulls the finished result.

## Privacy

Everything Telly learns stays on the TV. It reads Watch Next, app usage and what other apps report is playing, all on the device, and sends none of it anywhere. Its network requests go to TMDB (titles and artwork), themoviedb.org (where a title streams), Open-Meteo (weather, sent only an approximate position rounded to about 10 km), YouTube (trailers), and your own Mac if you set up Watch Later from clips.

## Design

Telly's rules are in [`DESIGN.md`](DESIGN.md), and every value in it is a token in [`Tv.java`](app/src/main/java/dev/couch/home/Tv.java). In short: borrow from Apple first, one left edge, three weights of type, focus that changes colour or depth but never spills out of its row, and nothing that pops or snaps.

Meet [Telly](design/telly/README.md), the little TV in the icon.

## Contributing

Issues and pull requests are welcome. Before changing a screen, read [`DESIGN.md`](DESIGN.md) and check the change on a real TV: [`AGENTS.md`](AGENTS.md) explains how, including the [`tv-check`](.claude/skills/tv-check/SKILL.md) routine coding agents follow. Ideas we've discussed but not built are in [`docs/IDEAS.md`](docs/IDEAS.md).

## Credits and licence

Telly is MIT-licensed. Data comes from TMDB and JustWatch, art from The Met's open-access collection, and weather from Open-Meteo. Full credits, font licences and trademark notes are in [`NOTICE.md`](NOTICE.md). Telly isn't affiliated with Google, Apple or any streaming service.
