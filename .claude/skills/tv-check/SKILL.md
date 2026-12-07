---
name: tv-check
description: Build Telly, install it on the TV, walk the key screens with the remote over adb, screenshot them and review each against DESIGN.md. Use before reporting any Telly UI change as done, or when asked to check, test or screenshot Telly on the TV.
---

# Check Telly on the TV

The TV's adb address is in `$TV` (for example `192.168.1.50:5555`, over wireless adb). Rules to review against are in `DESIGN.md`.

## 1. Build and install

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@17
set -a; source ~/.config/telly/env; set +a   # never print this file
./gradlew -q testDebugUnitTest assembleRelease
adb connect $TV
adb -s $TV install -r app/build/outputs/apk/release/app-release.apk
```

Installing doesn't disturb whatever is on screen.

## 2. Take over the TV politely

```sh
adb -s $TV shell "dumpsys power | grep -m1 mWakefulness; dumpsys media_session | grep -m3 'state=PlaybackState'"
```

- If the TV is **awake and something is PLAYING (state 3)**, ask the user before taking over.
- If the TV is **asleep**, waking it for testing is fine: `input keyevent KEYCODE_WAKEUP`.
- **Turn on test mode** before anything plays. Telly's trailers then play muted (someone at home who doesn't know the TV is being tested can be startled by a trailer's sound), and a small pill in the bottom-right corner, "Telly is being tested", shows over every app so they know why the TV is moving by itself:
  ```sh
  adb -s $TV shell am broadcast -a dev.couch.home.DUMP -n dev.couch.home/.DumpReceiver --ez testing true
  adb -s $TV logcat -d -s CouchDump:I | grep testing | tail -1   # should say "testing: true"
  ```
  The pill shows in your screenshots too; ignore it when reviewing. It needs the Home Button helper to be on (it draws the pill). Don't use the remote's mute key (`KEYCODE_VOLUME_MUTE`) instead: with the TV awake, the box doesn't control the volume, the key goes to the TV over HDMI-CEC as a toggle, and there's no way to read back whether the TV is muted. Test mode mutes Telly's own players only (Pick Tonight and the full-screen trailer); if a test opens another app that plays, keep it short. It switches itself off after two hours in case it's forgotten.

Open Home: `adb -s $TV shell am start -n dev.couch.home/.HomeActivity`. After an install that changes discovery data, allow about 25 s for the refresh. `logcat -d | grep CouchDiscovery` shows `Refreshed US edition: N titles`.

## 3. Walk the states and screenshot each

Send keys with `adb -s $TV shell input keyevent KEYCODE_DPAD_UP` (DOWN, LEFT, RIGHT, DPAD_CENTER, BACK). Wait about 1–2 s after each key before capturing:

```sh
adb -s $TV exec-out screencap -p > /tmp/couch-check/<name>.png
```

| Shot | How to get there |
|---|---|
| `home` | Home just opened, an app tile focused |
| `hero-watch` | Up twice: hero details, focus on Watch |
| `hero-round` | Then Right: focus on the trailer button |
| `titles-1..3` | Up once to the dots, then Right with a 2.5 s pause between shots. Look for a long description, a title without a logo and a badge |
| `row-open` | Down to the apps, then Down again: Continue Watching open |
| `apps` | Right until All Apps (about 25 presses stop at the end), then OK |
| `app-menu` | On an app, hold OK: `input keyevent --longpress KEYCODE_DPAD_CENTER`. Close it with BACK unless you mean to change Home |
| `move` | In the menu choose Move, press an arrow, then OK. **Put the app back where it was**: this edits the person's real Home |
| `settings` | Apps page, Down to the Telly row, Settings, OK |
| `search` | Left from the first app to Search (the first tile), OK. Type with `input text dune` (it goes through the page's keyboard handling). Right from the keyboard's last column enters the results. Shoot: before typing, results with a poster focused, a person (Down to People, OK), a title chosen into the hero, then Back twice. **Afterward clear Recent Searches** (Clear pill at the end of the row): your test searches would otherwise show on the household's TV |
| `ambient` | Open Home and leave the remote alone for 3 minutes (`sleep 190`), shoot, wait 45 s for the next work, then press a key: Home should return with focus where it was. While ambient shows, `dumpsys window windows` should list KEEP_SCREEN_ON for HomeActivity |

Changing Home while testing changes the household's real setup. Note the order first, make as few edits as you can, and restore it afterward. Count your key presses on a screenshot before acting on a tile. Don't `am force-stop dev.couch.home`: it turns off the Couch-as-Home helper (see `couch/AGENTS.md` to turn it back on). To bring Telly to the front, press Home or `am start` it. `am start` brings Telly back where it was left (it may reopen on the hero, with focus on Watch or the bookmark), so screenshot before any OK: a blind OK once saved a title to Watch Later.

Put several states in one image to compare (PIL, 2 × 2 at half size) and look at it.

To check motion, record the screen while you press keys, then look at the frames:

```sh
adb -s $TV shell screenrecord --time-limit 12 --size 1280x720 /sdcard/r.mp4 &   # then send keys
until [ -z "$(adb -s $TV shell pidof screenrecord)" ]; do sleep 1; done
adb -s $TV pull /sdcard/r.mp4 /tmp/couch-check/r.mp4
ffmpeg -loglevel error -i /tmp/couch-check/r.mp4 -vf "fps=6,scale=320:-1,tile=6x6" -frames:v 1 /tmp/couch-check/timeline.jpg
```

Use `fps=30` over a half-second window to inspect one transition. Wait for screenrecord to exit before pulling, or the file is unreadable.

## 4. Review against DESIGN.md

Open the matching Apple reference in `design/reference/` beside your shot. Then, for each shot, check:

- **Alignment:** text, first tile face and first card face share the 44 dp (88 px) left edge. Rows end at the same right edge.
- **Hierarchy:** metadata brighter and bolder than the description. Title logo shown when TMDB has one. Badge only when it's true.
- **Focus:** a focused button fills white and stays inside its outline, with no clipping or stray shadow. A focused tile isn't clipped.
- **Sections:** the header has its row under it (peeking at rest, open after Down), and there's more space above the header than below.
- **Text:** no stub descriptions, no word cut mid-line where whole sentences would fit, no overlaps with faces in the art.

Fix what's off, rebuild and shoot again. Report what you observed, not what you expect.

## 5. Finish

- Turn test mode off (`--ez testing false`, then the log should say "testing: false" and the pill is gone) before putting the TV to sleep or handing it back.
- Put the TV back to sleep if you woke it: `input keyevent KEYCODE_SLEEP`. Confirm `mWakefulness=Asleep`.
- Share the final screenshots as Markdown links. If the change alters a screen pictured in `design/reference/`, replace the matching `couch-*.jpg` there (1600 px wide JPEG) and update its notes.
- Delete `/tmp/couch-check`.
