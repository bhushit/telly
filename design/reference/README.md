# Design references

Telly borrows from the Apple TV app first (see [`DESIGN.md`](../../DESIGN.md)). These are the Apple screens it borrows from, with what was measured on them. Look at them before changing a screen they cover. When you borrow a new pattern, add it here: what you looked at, what it teaches, and the numbers.

The Apple screens were photographed on a 1080p TV running the Apple TV app on Google TV and measured from the photos (1 dp ≈ 2 px). The photos themselves aren't included, because they show Apple's interface and its shows' artwork.

## Apple TV app: hero and Continue Watching

Two states were measured: **Play focused**, a solid light fill with dark ink while the round buttons rest as dark glass, and **a round button focused** (›), while Play rests as an outlined pill.

- **Order.** Badge → title logo → metadata → description → actions.
- **Type ladder.** The title logo is about 30 dp tall. The metadata (`TV Show · Crime · Thriller`) is about 13 dp SemiBold and nearly white, with an outlined rating box. The description is about 12.5–13 dp, two lines, dimmer than the metadata. The badge is about 11 dp in a glass pill.
- **Spacing.** Badge → logo ≈ 15 dp, logo → metadata ≈ 12 dp, metadata → description ≈ 11 dp, description → buttons ≈ 17 dp. The text column is about 29% of the screen wide.
- **One left edge** for "Home", the badge, title, metadata, buttons, "Continue Watching" and the first card. A title logo with wide letter spacing still aligns left with the text column.
- **Sections.** The page dots sit centred above the next row. The row's header and the tops of its cards peek at the bottom of the screen. Cards are artwork only.

## Apple TV app: Search

- **The prompt is the page title:** a large magnifier and "Movies, Shows, Cast, and More" in display bold, dimmed until you type.
- **An alphabetical keyboard** six keys wide down the left, with an abc / 123 switch above and SPACE, delete and CLEAR below. Only the focused key fills.
- **Results on the right** under a hairline, as rows of portrait posters that carry their own title lettering.

## Telly today

Screenshots of Telly are in [`docs/screenshots/`](../../docs/screenshots/). Replace the matching one when a change alters a screen.

Where we differ on purpose: our app row sits between the hero and Continue Watching, because opening apps is a main job of a launcher. The primary button says **Watch**, because it opens the title's page in the provider app rather than starting playback.
