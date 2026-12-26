# Bysmuth

A lossless music player for Android. The cover melts into the rest of the screen, the controls are glass that really bends what's behind them, and if you like, the cover sits on a spinning CD.

<p align="center">
  <img src="docs/player.webp" width="24%" alt="The player: a cover with a ringed planet melts into the screen around it">
  <img src="docs/cd.webp" width="24%" alt="CD mode: the same cover printed on a turning disc, with a rainbow that stays in place">
  <img src="docs/lyrics.webp" width="24%" alt="Lyrics over the blurred cover, with the current line lit">
  <img src="docs/library.webp" width="24%" alt="The library, with covers behind a glass tab bar">
</p>

> **Early version.** It works on my phone, but there is no finished app to download yet. For now you [build it yourself](#build-it), or [try the concept in your browser](https://samncg.github.io/bysmuth/).

The artists, covers and lyrics in these pictures are invented.

## What it does

**Your music**
- Plays the songs on your phone: FLAC and WAV, plus MP3, AAC, Ogg and Opus. 24-bit files aren't cut down to 16 bits on the way out.
- Albums, playlists, favorites, search, and a queue that comes back at the same second after you close the app.
- Keeps playing in the background, with Android's own media controls.

**The player**
- Swipe the cover to change song, pull it down to close. Works held sideways too.
- The slider is a thin line until you touch it. Then a drop of glass grows out of it.
- Light and dark themes.

**CD mode**
- Your cover on a disc with the parts of a real CD: clear plastic centre, mirror band, print and rim.
- Choose how fast it turns, how strong the rainbow is, a bare silver disc, or light that moves when you tilt the phone.

**Lyrics**
- Reads lyrics from your song files and from `.lrc` files, line by line or word by word. Tap a line to jump there.
- No lyrics? Type or paste them, then tap along once to time them.

**Sound**
- A ten-band equalizer with a curve that shows what it really does to the sound. While it's off, every sample arrives exactly as it was.

**Spotify, if you set it up**
- Controls the Spotify app from the same player. See [Spotify](#spotify) for what it needs and what to watch out for.

## How the look works

None of these effects are videos or ready-made images. They are drawn on the phone's graphics chip.

- **Glass** ([Glass.kt](android/ui-glass/src/main/java/app/bysmuth/glass/Glass.kt)). Each bar has a curved rim, and the picture behind it is bent with Snell's law, by a slightly different amount for each colour. That's where the thin coloured edges come from.
- **Melting cover** ([Melt.kt](android/ui-glass/src/main/java/app/bysmuth/glass/Melt.kt)). The colours along each edge of the cover are pulled outwards, with a blur that grows with distance. The cover itself stays sharp almost to its edge.
- **The CD's rainbow** ([Disc.kt](android/ui-glass/src/main/java/app/bysmuth/glass/Disc.kt)). A CD's track lies 1.6 micrometres apart and sends every colour of light off at its own angle. The app calculates this for two lamps in a room, once, then turns only the print underneath.
- **Equalizer** ([Bank.kt](android/player/src/main/java/app/bysmuth/player/Bank.kt)). Neighbouring bands overlap, so the app works out how far to turn each filter until the result matches the sliders.

On my phone, about 760 frames with the disc turning had none late. That is a fast phone with a 120 Hz screen; slower ones haven't been tried.

| Android | What you get |
|---|---|
| 13 and newer | Everything above |
| 12 | Frosted glass that doesn't bend, and simpler versions of the melt and the disc |
| 10 and 11 | Tinted bars instead of glass, and the same simpler melt and disc |

The versions for Android 10 to 12 are written but have never been run.

## Build it

You need Java 17 and the Android SDK (platform 36, build tools 35.0.1). [Android Studio](https://developer.android.com/studio) brings both: open the `android` folder and press Run.

From a terminal, with a phone connected and `ANDROID_HOME` pointing to your SDK:

```
git clone https://github.com/samncg/bysmuth.git
cd bysmuth/android
./gradlew :app:installDebug
```

| Build | For |
|---|---|
| `debug` | Development |
| `measure` | Judging speed. As fast as a release, and installs over the debug build |
| `release` | A future store version: no Spotify code, no internet access. You sign it with your own key |

More for developers is in [android/README.md](android/README.md).

## Privacy

There are no accounts, ads or statistics. Release builds have no permission to use the internet at all.

Debug and measure builds do go online:

- **Lyrics.** When you open the lyrics of a song that has none, its title, artist, album and length go to [LRCLIB](https://lrclib.net). For your own music you can switch this off in Settings.
- **Spotify**, only after you connect it. Suggestions and similar artists send titles and artist names to [ListenBrainz](https://listenbrainz.org).

## Spotify

Without setup, the app builds normally and hides everything about Spotify. To use it, you need Spotify Premium, the Spotify app on your phone, and your own free registration at [developer.spotify.com](https://developer.spotify.com). The steps are in [android/README.md](android/README.md#spotify).

**Please read this first.** The Spotify part breaks some of [Spotify's rules](https://developer.spotify.com/policy): it blurs covers, shows lyrics next to Spotify's songs, and suggests songs with another service's help. Spotify could block your registration for it. Use it for yourself only, and don't pass on builds that contain it.

The sound comes from the Spotify app, so Bysmuth can't promise lossless playback there, and the equalizer doesn't apply.

## The concept, in your browser

**[Try it here](https://samncg.github.io/bysmuth/)**, best in Chrome or Edge.

This interactive concept came before the app. It has made-up albums, plays music made in the browser, and lets you import your own files, which never leave your device. The CD is the same as in the app. Other things have moved on since, so they look different there.

To run it from this repository, with Python installed, use `python -m http.server 4174 --directory concept-glass` and open <http://localhost:4174>. The very first idea, brushed metal like an old console, is in `concept`.

## What's where

| Folder | Contents |
|---|---|
| `android/app` | The screens |
| `android/ui-glass` | Glass, melting cover and disc |
| `android/player` | Playback, queue and equalizer |
| `android/library` | Songs, covers and playlists |
| `android/lyrics` | Reading and keeping lyrics |
| `android/spotify` | Everything about Spotify |
| `concept-glass`, `concept` | The browser concepts |
| [`PLAN.md`](PLAN.md) | What's done, what's next, and why things are the way they are |

## Not there yet

- Bit-perfect output to a USB DAC. For now, Android's mixer sits between the app and your headphones.
- Song credits, and finding music in your own library.
- Testing on mid-range phones, older Android versions and with a screen reader.
- A finished app to download.

## Licence

Bysmuth is free software under the [GNU General Public License v3.0](LICENSE). You may use, change and share it. If you share a changed version, share its source under the same licence.

- Spotify's Android library in `android/spotify/sdk` belongs to Spotify and is under the [Apache License 2.0](android/spotify/sdk/LICENSE).
- The Spotify name and logo are Spotify's trademarks and aren't covered by the licence above. Bysmuth isn't connected to or endorsed by Spotify.
