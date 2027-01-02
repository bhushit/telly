# Gaps against other TV home screens

What the stock onn home (Google TV), Apple TV (tvOS 26) and the popular Android TV launchers (Projectivy, FLauncher, ATV Launcher) do that Telly doesn't, as of 2026-12-01. This list is for choosing what to build. It isn't a plan to build everything. Each gap has a call:

- **Pick:** worth doing soon.
- **Later:** worth doing once the picks are done.
- **Skip:** not worth it for this household.

When we build one, move its notes to [`IDEAS.md`](IDEAS.md) or the code and mark it done here.

## 1. Owning the TV (foundation)

| Gap | Who has it | Telly today | Call |
|---|---|---|---|
| **The Home button opens Telly** | Every launcher that is Home; Projectivy's "override" | **Done (2026-12-01):** `HomeRedirect` replaces Google TV's home screen with Telly whenever it comes up, with no key filtering. `launcherx` stays enabled, so voice search still works. | — |
| **Voice search and the mic** | Google TV, Apple TV (Siri) | **Done (2026-12-01)** for our own Search: its mic key uses Google's voice typing. **Built (2026-12-24):** the remote's mic button can open Telly Voice instead of Google Assistant, once Telly is set as the TV's assistant (`TellyVoiceService`; DESIGN.md, "Telly Voice"). `launcherx` stays enabled. | — |
| **Quick settings from the remote** (the gear button: picture, sound, sleep, inputs, Bluetooth) | Google TV panel, tvOS Control Center | Settings has rows that open the system screens. On the onn, the gear stops working if `launcherx` is disabled. | **Later** |
| Notifications panel | Google TV | None | **Skip** |
| Profiles, kids profiles, parental controls | Google TV, Apple TV (profile picker on wake), Projectivy (time limits) | One household view | **Skip** unless the household changes |
| Telly as the system screensaver (shows over other apps when they sit idle) | Google TV ambient mode, Apple aerials | Ambient shows only when Telly is in front | **Later** (already in IDEAS) |
| Updating Telly without the Mac and adb | Play Store apps | Sideloaded from the Mac | **Later**: a small self-update from a feed on a home Mac |
| Screen reader and text size | Google TV, Apple TV | Not checked. Views are built in code, probably without content descriptions | **Skip** for now. Revisit if anyone needs it |

**How to own Home without breaking the mic.** Upstream already found the trade-off on this exact box (`docs/TROUBLESHOOTING.md`):

- **Option A: disable `launcherx`.** Telly becomes Home. On the onn this breaks voice search results ("Google Assistant is having trouble…"), the gear button, Google Photos album picking for ambient mode, and switching Google profiles.
- **Option B (recommended): keep `launcherx`.** Add a small accessibility helper that catches the Home press and opens Telly. Upstream's `HomeKeyService` does this, and Projectivy uses the same approach. The mic keeps working because Google's results screen opens over Couch.
  - Known cost on some sets: holding a button stops repeating while the helper filters keys, so a held Volume Down steps only once. Single presses are fine. Test it on the onn first.

## 2. Finding something to watch

| Gap | Who has it | Telly today | Call |
|---|---|---|---|
| **Search across services** (type or say a title, see where it streams, open it) | Google TV, Apple TV app | **Done (2026-12-01):** our own Search page (TMDB plus JustWatch), see `DESIGN.md` → Search | — |
| **Continue Watching from every app** | Google TV (apps report through Google's Engage SDK, which we can't read), Apple TV Up Next | Netflix and Prime Video only. Hulu, Disney+, HBO Max and Apple TV publish nothing we can read | **Pick**: the now-playing log may fill the gap. Testing tonight |
| **A title page**: seasons and episodes, cast, "also on", ratings | Apple TV app, Google TV | Hero plus the ⋯ menu. No episode list, so the furthest we go is "open in the app" | **Later**: worth it once personal picks exist |
| **The app's own row when its icon is focused** (Apple's Top Shelf; old Android TV app channels) | Apple TV, Android TV classic | App tiles only | **Later**: first check whether Android lets us read other apps' channels on this box. If it doesn't, skip |
| Personal recommendations ("because you watched…") | Google TV, Apple TV | TMDB trending, filtered to our services | **Later** (in IDEAS, next after now playing) |
| A watchlist shared with your phone (add from Google Search or the Apple TV app on the phone) | Google TV, Apple TV | Watch Later is local, plus saved YouTube clips | **Later**: a "send to TV" path through the Mac mini |
| Trailer previews on focus | Netflix, Apple TV, Google TV | Trailer button | **Pick, together** (in IDEAS) |
| Live TV, sports scores, free channels (Freeplay, Pluto) | Google TV Live tab and sports briefs, Apple TV sports | None | **Skip** unless sports matter |
| Gemini and AI answers on the TV, a "Short videos for you" row | Google TV (2026) | None | **Skip**. Our agent-fed screens cover the useful part |

## 3. Home itself

| Gap | Who has it | Telly today | Call |
|---|---|---|---|
| **Coming back to the same place after Back** | Apple TV | Lands on the first slide | **Pick** (in IDEAS, small) |
| Now playing on Home (music playing in the background) | Apple TV | None, though the now-playing listener could provide it | **Later** |
| App folders | Apple TV | Not needed for about 8 apps | **Skip** |
| Switching HDMI inputs from Home, or starting on an input at power-on | Projectivy, upstream launcher | A Settings row | **Skip** unless something is plugged in |
| Clock on Home | Google TV | Ambient only (Apple doesn't show one on Home either) | **Skip** |
| Smart home panel, doorbell picture-in-picture | Google TV (Google Home), Apple TV (HomeKit cameras) | None | **Later** (agent-fed screens in IDEAS) |
| Photos on the idle screen | Google TV, Apple TV Memories | The Met | **Later** (in IDEAS) |

## Where Telly is already ahead

These are worth protecting while we close gaps:

- No ads and no sponsored row.
- One cross-service hero filtered to the services we pay for.
- Watch Later fed by saved recap clips.
- Removable Continue Watching.
- A full-screen museum painting when idle.
- A home that is our own list and order.

## Recommended order

1. ~~**Own the Home button.**~~ Done 2026-12-01. It ended up simpler than option B: the helper watches for Google's home screen instead of catching the key, so held buttons are never touched.
2. ~~**Add Search.**~~ Done 2026-12-01: our own page, not a hand-off.
3. **Fill Continue Watching** from now playing (testing tonight).
4. **Return to the same place after Back.**
5. **Trailer previews**, together.
