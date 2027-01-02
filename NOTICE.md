# Credits and third-party notices

Telly's own code, documentation and Telly character art are under the [MIT licence](LICENSE). The following are not ours, and keep their own terms.

## Data and services

- **TMDB.** Titles, artwork, logos, ratings, trailers and people come from [The Movie Database](https://www.themoviedb.org) API. Telly uses the TMDB API but is not endorsed or certified by TMDB. Telly shows this notice and TMDB's logo (`tmdb_credit.png`) in its Settings, as TMDB's terms require. You need your own API token.
- **JustWatch.** US streaming availability comes from JustWatch, through TMDB's watch-provider data and title pages. Credited in Settings.
- **MDBList.** [MDBList](https://mdblist.com) supplies IMDb user ratings and Rotten Tomatoes audience scores for the optional review score feature, which uses your personal API key.
- **Open-Meteo.** Local weather on the ambient screen comes from [Open-Meteo](https://open-meteo.com) (CC BY 4.0).
- **YouTube.** Trailers play in YouTube's embedded player, unmodified, under YouTube's terms.
- **Google Gemini.** If you build Telly with your own Gemini API key, Telly Voice sends the words it heard and the list of commands to the [Gemini API](https://ai.google.dev/gemini-api/terms) to pick a command, under Google's terms. Without a key, nothing is sent.

## Software and models

- **Cactus** by [Cactus Compute](https://github.com/cactus-compute/cactus), under the Apache License 2.0 (`app/src/main/assets/licenses/cactus.txt`). Telly Voice runs Cactus on the TV to understand speech. `app/src/main/jniLibs/armeabi-v7a/libcactus_bin.so` is the unmodified `android-armv7/cactus` program from Cactus release 4.2.2 ([Hugging Face](https://huggingface.co/Cactus-Compute/cactus/tree/main/releases/4.2.2), SHA-256 `f81c9649…ee399cd`), renamed so Android will install it.
- **Whistle** and **Needle 3**, Cactus Compute's speech and command models, under the Apache License 2.0 (same text as above). They aren't in this repository: Telly downloads them from Hugging Face ([Whistle](https://huggingface.co/Cactus-Compute/whistle), [Needle 3](https://huggingface.co/Cactus-Compute/needle3)) the first time Telly Voice is used.

## Artwork and fonts

- **The Metropolitan Museum of Art.** The paintings on the ambient screen (`app/src/main/assets/met/`) are from The Met's [Open Access](https://www.metmuseum.org/about-the-met/policies-and-documents/open-access) collection, released into the public domain under CC0. Each work's title, artist and date are in `met.json` and shown on screen.
- **Inter** by Rasmus Andersson, under the SIL Open Font License 1.1 (`app/src/main/assets/licenses/inter.txt`).
- **Limelight** by Sorkin Type Co, under the SIL Open Font License 1.1 (`app/src/main/assets/licenses/limelight.txt`). Used for The Telly Awards wordmark and award names.
- **Telly's face and name.** The flat drawings of the face and the word "telly", and the shiny face, are this project's own. The eyes are the two l's of "telly", whose letters start from **Sniglet** by Haley Fiege, under the SIL Open Font License 1.1. The shiny face is rendered with [three.js](https://threejs.org) (MIT); only rendered frames ship in the app. See [`design/telly/`](design/telly/README.md).
- **The retro TV**, Telly's previous character (kept in `design/telly/archive/retro-tv/`), was generated with OpenAI's GPT Image 2 from our own descriptions, its style inspired by Y2K-era translucent electronics and the 3D icon style on agentcard.com; none of their artwork was used.

## Trademarks

App and service names and logos (Netflix, Prime Video, Hulu, Disney+, HBO Max, Peacock, Apple TV, YouTube and others) are trademarks of their owners. Telly shows them only to identify the apps installed on the TV and the services that carry a title. Telly is not affiliated with, endorsed by or sponsored by any of them, by Google, or by Apple. "Apple TV" and "tvOS" are trademarks of Apple Inc.; Telly's design follows the Apple TV app's published patterns but contains none of Apple's assets.

IMDb and Rotten Tomatoes are trademarks of their respective owners. Personal builds can use the yellow badge from the [IMDb Brand Toolkit](https://brand.imdb.com/) and the red and green Popcornmeter icons from [Rotten Tomatoes](https://www.rottentomatoes.com/help_desk/licensing). The source tree supplies Telly's own [star](app/src/main/res/drawable/ic_pick.xml) and [popcorn bucket](app/src/main/res/drawable/ic_popcorn.xml).

## Prior work

The way Telly takes over the Home button on Google TV, and much of what is known about Android TV's Watch Next and stock-launcher quirks, comes from the research in [CleanYourTV](https://github.com/Gathin23/cleanyourtv) (MIT), the project Telly began inside. Telly's code is its own.
