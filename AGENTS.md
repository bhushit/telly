# Telly: guide for coding agents

Telly is an Android TV launcher (package `dev.couch.home`; the code still uses its first name, Couch). It's developed on an onn 4K Pro running Google TV 14. The [README](README.md) covers what it is and how to build it. This file covers how to work on it. If you've been asked to set Telly up on someone's TV, follow [`PROMPT.md`](PROMPT.md).

The commands below address the TV through `$TV`, its adb address (for example `export TV=192.168.1.50:5555`).

## Before any UI work

- Read [`DESIGN.md`](DESIGN.md). It holds the type ladder, the hero order, the layout grid and the focus rules, all modelled on the Apple TV app.
- Build views from the tokens in [`Tv.java`](app/src/main/java/dev/couch/home/Tv.java): `Tv.text(ctx, Tv.Type.X)`, `Tv.INSET`, `Tv.GAP`, `Tv.faceWidth`, `Tv.buttonSurface`. Don't inline a font size, colour, margin or focus style. If a value is missing, add it to `Tv.java` and `DESIGN.md` together.
- When in doubt, do what the Apple TV app does. Measurements of the Apple screens we borrow from, and screenshots of ours, are in [`design/reference/`](design/reference/README.md).
- Telly's character and logo files are in [`design/telly/`](design/telly/README.md). Use them; never draw a new mark.

## Ideas

Ideas we've discussed but not built live in [`docs/IDEAS.md`](docs/IDEAS.md), with what we already know about each. Check it before proposing something new, and add to it when a new idea comes up. [`docs/GAPS.md`](docs/GAPS.md) compares Telly with Google TV, Apple TV and other launchers, and says which gaps are worth closing.

## Build

Settings are read from the environment at build time (see the README). A build without `TMDB_READ_ACCESS_TOKEN` quietly drops recommendations, title logos, ratings and badges.

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
set -a; source ~/.config/telly/env; set +a   # holds the TMDB token: never print this file
./gradlew testDebugUnitTest assembleRelease
adb -s $TV install -r app/build/outputs/apk/release/app-release.apk
```

## Jobs on a home Mac

[`tools/clips`](tools/clips/README.md) turns a YouTube playlist of saved clips into the Watch Later feed the TV pulls over the home network. [`tools/met`](tools/met/README.md) builds the bundled set of paintings for the ambient screen.

## One-time setup on the TV

Both survive app updates (`install -r`) and restarts.

- **Now playing.** Telly reads what other apps report is playing (`NowPlayingListener`). After a fresh install, grant it again:
  `adb -s $TV shell cmd notification allow_listener dev.couch.home/dev.couch.home.NowPlayingListener`
- **Telly as Home.** `HomeRedirect` opens Telly whenever Google TV's home screen comes up (the Home button, Back out of an app, a restart). Google's launcher stays enabled, because disabling it breaks voice search on Google TV. Enable it with:
  `adb -s $TV shell 'h=dev.couch.home/dev.couch.home.HomeRedirect; cur=$(settings get secure enabled_accessibility_services); case "$cur" in *$h*) ;; null|"") settings put secure enabled_accessibility_services $h ;; *) settings put secure enabled_accessibility_services "$cur:$h" ;; esac; settings put secure accessibility_enabled 1'`
  This adds the helper to any accessibility services already on, instead of replacing them.
  **Never `am force-stop dev.couch.home`**: Android turns the helper off when its app is force-stopped. If it happens, run the command above again. Telly's Settings → Home Button shows whether it's on.
- **Telly Voice on the Mic button** (optional). `adb -s $TV shell cmd role add-role-holder android.app.role.ASSISTANT dev.couch.home`. Google Assistant's package is `com.google.android.katniss`; use it in the same command to switch back. Settings → TV → Voice Button shows which one the Mic button opens.

## Diagnostics on the TV

Release builds keep Telly's files private, so ask Telly to print what it sees to logcat:
`adb -s $TV shell am broadcast -a dev.couch.home.DUMP -n dev.couch.home/.DumpReceiver`, then `adb -s $TV logcat -d -s CouchDump:I`. It lists every Continue Watching entry the apps publish and why each is shown or not, the watch history (what's being watched now, then the latest entries), plus a per-app summary of the now-playing log.

The watch history (`History`, `Viewing`) lives in `files/history.jsonl` on the TV and is built from what other apps report is playing, Continue Watching and, for Apple TV, its player's on-screen label (read by `HomeRedirect`). To rebuild it from the raw playback log after changing how sessions are read, add `--ez rebuild_history true` to the broadcast above, then dump again.

## Verify on the TV before saying it's done

Use the [`tv-check`](.claude/skills/tv-check/SKILL.md) skill. In short:

- The TV is someone's living room. If something is playing, ask before taking it over. If the TV is asleep, waking it for testing is fine; put it back to sleep afterward (`input keyevent KEYCODE_SLEEP`).
- Turn on test mode before you start (the DUMP broadcast above with `--ez testing true`) and off when you finish (`--ez testing false`), before putting the TV to sleep or handing it back. People at home who don't know the TV is being tested can be startled by it: test mode plays Telly's trailers muted and shows a small "Telly is being tested" pill in the bottom-right corner over every app. Don't use the mute key: with the TV awake it toggles the TV's own mute over HDMI-CEC, which can't be read back. Test mode switches itself off after two hours.
- Screenshot the states listed in `DESIGN.md` → "Done means checked on the TV", look at each one against the rules, and fix what's off before reporting.
- Share the screenshots as links.
