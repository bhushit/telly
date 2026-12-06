# Early product notes

> Written in November 2026, when Telly was still called Couch Home. Parts describe prototypes that no longer exist (a Netflix chart, Pick Tonight, Briefing). The design-decision table and the product direction still hold. The current visual rules are in [`DESIGN.md`](../DESIGN.md).

Couch Home is a living-room launcher. Someone picking up the remote usually has one of three intentions: finish a show, find something worth starting, or open an app they already have in mind. Give those intentions the best positions on screen. Make the room feel considered even when nobody has chosen anything to watch.

The launcher is **Telly** (named 2026-12-05; formerly Couch Commander): a small retro TV in glossy teal plastic with a pixel smile. Its files and how they were made are in [`design/telly/`](../design/telly/README.md). On Home, the small Telly in the corner carries the identity on its own.

## On-device discovery

Home checks for a new edition once a day while the app is open. It samples TMDB's weekly trends and mixes movies and series across the household's US services using JustWatch subscription availability. A successful refresh replaces the local edition. The TV downloads backdrops directly and keeps a bounded disk cache.

For a personal build, export `TMDB_READ_ACCESS_TOKEN` in the Gradle build environment. The token is included in that APK. Builds without a token can display the saved edition or the bundled starter titles.

From Favorites, press Up to pause the artwork on its current title. Left and Right browse, OK opens the provider, and Up focuses the provider, trailer, and bookmark controls. Down from Favorites reaches Continue Watching, followed by Saved when it contains titles. The provider action tries a title link first and reports when it falls back to opening the service.

## What the current Home teaches us

The earlier *Spring* composition is worth keeping. The character looks across the frame toward the title, the left side is quiet enough for type, and the artwork reaches the screen edges. In the earlier layout a thin outline carried most of the focus signal, the clock crossed a bright patch of amber, and two resume cards and three studio shorts shared the same baseline. The Continue watching view gives the current viewing task a single shelf. Preview the longest title and the brightest artwork whenever changing its layout.

| Design decision | How to apply it |
| --- | --- |
| Compose around the subject | Choose a wide still with room for the title and action. Check faces, subtitles baked into art, and the clock at the final crop. Use a small tonal backing where controls cross a bright patch. Leave the rest of the image luminous. |
| Give text and actions stable places | Align the visible edge of a title logo with the synopsis and primary action. Transparent padding in a logo can make aligned boxes look crooked. Keep the button in place as one-line titles become two. Judge the smallest essential label from the sofa. |
| Show exactly where OK will act | Give the focused card both a small lift in size and a crisp edge, with clearance around the shelf ends. Keep the active tab understated when focus moves into content. Give a press visible feedback. |
| Choreograph browsing | Move focus on each D-pad press. When browsing quickly, let the large image follow once the viewer settles. Keep the previous image visible while the next one loads. With reduced motion, use an immediate state change and retain a clear focus outline. |
| Let a shelf explain its purpose | Build resume cards from the title, service and available episode or progress information. They should render immediately without a poster request. A discovery card earns it with a recognizable title and artwork. Use consistent spacing within each group and enough space between groups to read their labels as distinct. |
| Design for the artwork we actually get | Give a landscape still, portrait poster, title logo, and provider thumbnail separate jobs. If only a poster exists, show it intact beside a typeset title on a quiet field. If art fails, the title, source, and action should still make a complete card. Keep promotional lettering out of the hero when cleaner assets exist. |

Apple’s living-room guidance informs composition and legibility at a distance. Android’s focus model applies directly to this app. Use the community tvOS checklist to review the path through a screen with a remote. [Apple’s tvOS principles](https://developer.apple.com/design/human-interface-guidelines/designing-for-tvos/) · [Android TV focus system](https://developer.android.com/design/ui/tv/guides/styles/focus-system) · [Community tvOS design guidelines](https://www.skills.sh/ehmo/platform-design-skills/tvos-design-guidelines)

## Where each experience belongs

**Home.** Open on a full-screen still and a row showing six app tiles at a time. Left and Right scroll through Favorites in the same order as the Apps library, with All Apps at the end. OK opens the focused app. Up browses the three featured films with Left and Right, and OK uses the movie ID from Tudum to open the film in Netflix for Android TV. The TV link requests title details and leaves playback to Netflix. For a featured film with a known trailer, press Up again to reach Watch trailer. OK plays the official trailer in a full-screen YouTube embed, and Back returns to the film. Down from the apps opens Continue watching. All Apps opens the library, where favorites, settings, Briefing, and Pick tonight remain available.

The Netflix trial reads the [U.S. weekly movie chart](https://www.netflix.com/tudum/top10/united-states) when Home resumes, reusing a successful fetch for twelve hours. Every rank carries its chart date. An offline installation starts with the November 16–22, 2026 edition. The three matching titles have bundled stills from TMDB, sized for the 1080p launcher surface. New titles use the landscape image supplied by Tudum. A missing image leaves the title and action readable. The preview uses Netflix for this household and leaves other services as app shortcuts. Artwork credits appear in Settings.

**Pick tonight.** Make this the place to decide together. Build on the existing save/pass shortlist. Start with a small set drawn from one named list or trending source, then check which titles the household can play through its chosen services and region. Explain one reason per choice, such as “On your list · 92 min.” Label uncertain access or rental pricing before the handoff. An installed app alone does not establish a subscription. Give a shortlist a direct path to the chosen title.

**Watch history.** Treat provider-reported progress, opening a title, saving it for tonight, and explicitly marking it watched as different events. Only show a progress bar when position and duration are known. Let viewers correct a watched title or remove it from history. Start personalization with these understandable signals, and keep the first-run experience useful with zero history.

**Briefing.** Use the existing narrated *Earthrise* story as the model for one finished edition. Give it an editorial still, a headline that reads across the room, a source, and a duration. Keep Listen/Pause in a stable position. Offer a clearly titled related video when it adds something the still and narration cannot convey. A viewer returning from the video should land on the same story.

**Art and idle.** Let a well-chosen piece appear on a quiet Home or fill the screen when idle. Give the viewer an intentional way to linger. On remote input, reveal the familiar navigation and restore the previous selection. Use the same care with composition and attribution as with film art. Keep music generation outside this phase.

## Order of work

1. **Finish one evening on Home.** Use a real in-progress episode and the three studio shorts. Tune focus, group separation, contrast, and the return from playback. This is the reference interaction for the rest of the product.
2. **Prove one recommendation end to end.** Take one household service and one curated list through availability, a short explanation, save/pass, and playback. Check what the launcher can honestly record when the viewer returns. Use the result to decide what catalog and history work is worth expanding.
3. **Carry the same quality into one Briefing and one idle artwork.** Verify listen, pause, video handoff, and return to Home. Expand the collection once those paths work well from the sofa.

## How to review a change

Start with the interaction that matters. Use Impeccable’s critique approach to identify the largest obstacle to that task. Use its polish pass afterward for type, alignment, contrast, and transitions. [Impeccable critique](https://www.skills.sh/pbakaus/impeccable/critique) · [Impeccable polish](https://www.skills.sh/pbakaus/impeccable/polish)

- **First glance.** Show the real TV from the normal seat. Ask someone to point to the current selection and say what OK will do. Record where they hesitate.
- **One remote journey.** Capture Home → browse three titles quickly → open a title → Back. Check every focus move, the artwork during loading, and the exact card restored on return.
- **Difficult content.** Repeat with the brightest still, a long two-line title, a provider thumbnail with lettering, missing art, and empty history. Check that the primary action stays legible and in place.
- **Review the evidence.** Compare the same state before and after. Keep one still for composition and one short recording for motion. Write down the observed problem, the single change made, and whether the original task became easier on the TV.
