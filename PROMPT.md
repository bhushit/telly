# The prompt

Paste the prompt below into a coding agent that can run commands (Claude Code, Codex, Gemini CLI or similar). Run the agent on a computer on the same Wi-Fi as the TV, from inside a clone of this repo:

```sh
git clone https://github.com/bhushit/telly
cd telly
```

Before you start, on the TV: open Settings → System → About and press OK on **Android TV OS build** seven times. On older Android TV, the path is Settings → Device Preferences → About → **Build**. Then go back to Developer options and turn on **USB debugging**, plus **Network debugging** or **Wireless debugging** if your TV has either. Keep the TV on.

---

I want to make Telly the home screen on my Android TV or Google TV. My TV is: <MODEL, OR "NOT SURE">.

You're working in a clone of the Telly repo. Read `README.md` and `AGENTS.md` first. Work on the real TV one step at a time, and check each step with a screenshot pulled from the TV (`adb exec-out screencap -p`). Ask me before anything that depends on my preferences, and before installing anything on this computer.

**Connect**
- Find the TV on my network: try `adb mdns services`, `dns-sd -B _adb-tls-connect._tcp`, the ARP table, or ask me for its IP address. Connect over adb on port 5555.
- If port 5555 is closed and the TV offers only Wireless debugging (most Google TV devices), ask me for the pairing code and port from Developer options → Wireless debugging → Pair device with pairing code. Then run `adb pair`, `adb connect`, and `adb tcpip 5555`.
- Tell me when an "Allow debugging?" prompt is about to appear on the TV, so I can accept it.
- On macOS, if `adb` reports "No route to host" while the port is open, macOS's Local Network privacy is blocking it. Ask me to allow the terminal under System Settings → Privacy & Security → Local Network.
- Use `adb -s <address>` for every command, and keep the address in `$TV` as `AGENTS.md` does.

**Check the TV before changing anything**
- It must run Android 8 or later (`getprop ro.build.version.sdk` of 26 or higher).
- Check whether it's Google TV (`pm list packages com.google.android.apps.tv.launcherx`) or plain Android TV, and tell me which.
- If something is playing, ask me before you press any keys.
- Never disable or uninstall the TV's own launcher. Telly sits on top of it.

**Get ready to build**
- Telly needs JDK 17 and the Android SDK (platform 34, build-tools 34). Check what's installed. If something is missing, tell me what you'd install and how, and wait for my go-ahead.
- Telly needs a free TMDB API read access token for picks, search and artwork. Don't ask me to paste it into this chat. Instead, create `~/.config/telly/env` containing the line `TMDB_READ_ACCESS_TOKEN=`, and ask me to get a token at https://www.themoviedb.org/settings/api and paste it after the `=` myself. Never print that file. If I don't want a token, build without it: Telly still works as a launcher.
- Skip `TELLY_CLIPS_URL` unless I ask about Watch Later from YouTube clips (`tools/clips`).

**Build and install**
- Build as `AGENTS.md` → Build describes: source the env file, then run `./gradlew testDebugUnitTest assembleRelease`.
- Install with `adb -s $TV install -r app/build/outputs/apk/release/app-release.apk`. If the install hangs on Android 14, it's waiting for a confirmation on the TV: tell me to look, or push the APK and run `pm install -r` from the shell.

**Grant what Telly needs, once**
- App usage, to fill Home with the apps I use most: `appops set dev.couch.home GET_USAGE_STATS allow`.
- Now playing: `cmd notification allow_listener dev.couch.home/dev.couch.home.NowPlayingListener`.
- The Home button. Read `settings get secure enabled_accessibility_services` first. Add `dev.couch.home/dev.couch.home.HomeRedirect` to that list, separated by a colon, rather than replacing it, so any other accessibility service I use (a screen reader, for example) stays on. Then run `settings put secure accessibility_enabled 1`.
- Never run `am force-stop dev.couch.home`. Android turns the Home helper off when Telly is force-stopped.
- Open Telly's Settings with me. Show me the **Allow** rows for Continue Watching and Local Weather, and let me choose.

**Check it works**
- Press Home (`input keyevent KEYCODE_HOME`) and confirm Telly comes up. Screenshot Home, Search and Settings, and check that Settings → Home Button says "Opens Telly".
- Show me how to arrange Home: hold OK on an app to add it, remove it or move it.
- If the TV was asleep when you started, put it back to sleep (`input keyevent KEYCODE_SLEEP`).

**Finish: turn debugging off**
- When everything works, run `adb disconnect`. Then walk me through switching off **USB debugging**, **Network debugging** and **Wireless debugging** in Developer options, whichever my TV has.
- Confirm from this computer that the TV no longer accepts connections: `adb connect` to its address should fail.
- Tell me Telly keeps working with debugging off. Updating it later, or turning the Home button back on after a force-stop, needs debugging on again for a few minutes.
- If I ever want Telly gone: turn debugging on, run `adb uninstall dev.couch.home`, and turn debugging off again. Google TV's own home screen comes straight back.
