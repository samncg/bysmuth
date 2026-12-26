# Bysmuth app plan

A lossless music player for Android. Cover art fills the top of the screen, stays sharp almost to its edges, carries on as a blur behind the controls and fades to white or black with the theme. Controls are liquid glass.

The interactive concept is in `concept-glass/`, and the Android app is in `android/`. The first direction (brushed metal, old console) is kept in `concept/`. The square cover is the default; an optional CD mode puts the cover on a spinning disc.

## What the app does

| Area | Local files | Spotify |
|---|---|---|
| Playback | Decoded in the app, bit-perfect over USB where the phone allows it | Played by the installed Spotify app, controlled by ours |
| Cover art | Melts into the background. Swipe it to change song, hold it for a glass lens, pull it down to close | Whole square, never altered, over a plain gradient in the cover's colours |
| Controls | Gestures and buttons | Ordinary buttons only |
| Equalizer | Ten bands and six ready-made settings, and the app says when it changes the sound | No. The Spotify app makes the sound, and only controlling it is possible |
| CD mode | Optional. The cover is printed on a disc that spins while playing | Only in private builds. Spotify's rules want the cover to stay square |
| Lyrics | Timed lyrics that follow the song. Tap a line to jump to it | Only in private builds, from LRCLIB. Spotify's policy rules it out |
| Credits | Everyone who made the song. Tap a name to see everything they did in your library | Only what Spotify supplies |
| Discovery | Forgotten songs, similar songs, and new music from outside your library | Only in private builds: songs and artists that go with yours, from ListenBrainz. Spotify closed its own tools to new apps |
| Themes | Light, dark, or follow the phone | Same |
| Playlists | Yes | Kept separate, never mixed with local files |

## Why Spotify is treated differently

These come from Spotify's Developer Policy and design guidelines. They shape the product, so they are settled here rather than late in the build.

- **No gestures.** Spotify playback may not be controlled by gestures, voice, eyes or haptics. Swiping the cover to change song is local only.
- **Covers stay as they are.** No cropping, covering, blurring, animating or distorting, and corners of 4 px on phones and 8 px on large screens. The melting background and CD mode break this, and the design guidelines ask for a gradient in the cover's colours instead. Decided on 25 December 2026, for the private builds: the player, the bar and the pages of albums and playlists melt Spotify's covers all the same. That goes against this rule, so it has to go back to the plain gradient before anyone else gets the app or Spotify is asked for more access. In lists the covers stay whole and end before the glass bars.
- **No mixing** with other audio or another service's content, and no analysis of the sound. That rules out mixed playlists, crossfades and visualisers.
- **No lyrics.** The policy forbids combining Spotify streams with content from another service and names song lyrics as an example. Credits from another source fall under the same rule as I read it. Decided on 25 December 2026, for the private builds: they show lyrics from LRCLIB beside Spotify's songs all the same. Like the melted covers, this has to go before anyone else gets the app or Spotify is asked for more access.
- **At most 20 things in a row** when browsing, followed by a link into the Spotify app. Every Spotify page and player shows Spotify's logo or icon.
- **No recommendations.** Spotify closed recommendations and related artists to new apps in November 2024, and removed new releases and artist top tracks in February 2026. Private builds have song discovery and artist pages all the same, since 25 December 2026: they ask ListenBrainz what people play together and look those songs up in Spotify. Like the lyrics, that combines Spotify with another service, so it has to go before anyone else gets the app or Spotify is asked for more access.
- **Nothing is kept.** Titles, covers and playlists may only be held briefly. Bysmuth keeps them in memory and stores only the encrypted key that lets it in. Disconnecting deletes that at once; the limit is five days.
- **No raw audio.** The Android SDK only controls the Spotify app, so we can't promise lossless playback for Spotify.
- **Small audience.** Since 8 December 2026 the starting level is called Personal: the owner needs Premium, and up to five other people can be named as users. The next level, Business, no longer asks for a minimum number of listeners but does verify the company behind the app.
- **No commercial use** of apps that stream from Spotify.

The policy page I read on 25 December 2026 takes effect on 7 January 2027, and new developers have to follow it from the day they sign up.

**One rule is unclear.** An app may not be "integrated with streams or any other content from another service". Spotify doesn't say whether the listener's own files count. Decided on 25 December 2026: Spotify goes only into private builds, on its own page and never mixed with local files. Store builds contain no Spotify code and don't ask for internet access. A small risk remains that Spotify objects and blocks the registration.

Before anyone else uses the private version, it needs a privacy policy and terms of use. Spotify requires both.

**The source is public, the builds are not.** Since 26 December 2026 the code is on GitHub, Spotify module included. "Private builds" are the `debug` and `measure` builds that someone makes for themselves with their own Spotify registration. No app with Spotify in it is handed out.

**The plan:** ship local files first. Treat Spotify as a private beta until extended access is granted, and keep it in its own module so the app is complete without it.

## Lyrics, credits and discovery

All three are for local files. Everything that works offline comes first. Anything that contacts a server is off until the listener turns it on, and the app says what it sends.

### Lyrics

**On screen**
- A lyrics button in the player's bottom bar. The lines take the place of the cover, over the same full blur that CD mode uses.
- The current line is bright and the rest are dimmed. Lines move up on the same spring as a song change. Where a file has word timings, words fill in as they are sung.
- Tap a line to jump there. Scroll freely, and it returns to the current line after a few seconds.
- Timing follows what is heard, not what is sent, because Bluetooth can lag. A nudge control fixes lyrics that run early or late, and the app remembers it for that song.
- Lyrics without timings scroll as plain text. The listener can tap along once to time them.
- Songs without lyrics say so and offer to search, paste or import.

**Where they come from, in this order**
1. Lyrics inside the file (`SYLT`, `USLT` or `LYRICS` tags).
2. An `.lrc` file with the same name beside the song. Android hides these from music apps, so the listener chooses their folder once.
3. LRCLIB, a free, open lyrics database. It needs no key and matches on title, artist, album and length, within 2 seconds. Results are saved on the phone.

**The catch:** lyrics are copyrighted. LRCLIB's documentation says nothing about publishers' permission, so the database being free doesn't settle whether a store release may show them. Musixmatch and LyricFind sell licensed lyrics. Lyrics from the listener's own files don't depend on either.

### Credits

**On screen**
- "Credits" in the song menu opens a sheet grouped by role: performers with their instruments, writers, producers, engineers.
- Tap a name to see every song in your library that person worked on. This is the part most players don't have.
- Each sheet says where its credits came from. Missing roles are left out rather than guessed.

**Where they come from, in this order**
1. The file's own tags (composer, lyricist, performer, producer, engineer, mixer).
2. MusicBrainz, which lists people by role for each recording and work. Its core data is public domain. The limit is one request a second, so credits load when a song is opened and fill in slowly in the background, only on Wi-Fi.

Songs are matched by the MusicBrainz ID in the file when there is one, and otherwise by title, artist, album and length. An uncertain match asks the listener instead of showing the wrong people.

### Discovery

**From your own library, offline**
- **Forgotten songs:** added but never played, or not played in a year.
- **Sounds like this:** similar songs, compared on the phone by tempo, energy and tone. This also powers a "keep playing" option when the queue ends.
- **Same people:** other songs by the same producer, writer or player, taken from the credits.

**From outside your library, if turned on**
- **New releases** by artists you own, from ListenBrainz.
- **Artists and songs like these**, from ListenBrainz. Works for Spotify's songs in private builds; the same lookup can serve the listener's own files. Personal picks need a ListenBrainz account and sharing what you play, so that is a separate choice.
- **Previews:** short clips from Apple's search service. Apple requires its store badge and a credit beside each clip, streaming only with nothing saved, and use only to promote that song. So there is no endless preview feed. The limit is about 20 searches a minute.
- Every suggestion gives its reason, such as "Same producer as Low Orbit Motel".

The app can't play full songs you don't own. A suggestion ends in a preview, a wishlist or a link to a store.

**Not using Last.fm:** its terms now cover small, personal, non-commercial projects only, and need a paid Last.fm account.

## Architecture

- **UI:** Kotlin and Jetpack Compose, single activity.
- **Glass:** an AGSL `RuntimeShader` applied through `RenderEffect`, which needs Android 13. It uses the same maths as the concept: a curved rim, Snell's law, and a different refractive index per wavelength. Android 12 and older get frosted glass. The bright rim is fixed in place: it doesn't follow touch, tilt or time.
- **Melting cover:** an AGSL shader on the same canvas as the player's glass, so the glass bends the picture behind it in one pass. `concept-glass/melt.js` has the maths: the colours at each edge of the cover pulled outwards, a blur that grows with distance, then a fade to the theme colour. In the app all four edges behave the same: sharp until the last 5% of the cover, and no blur at all where the cover meets the end of the screen or card. The concept still blurs the top and bottom earlier. The pages of albums and playlists fade to the average colour of the cover's lowest edge instead of black or white, all the way down; their text turns white or black, whichever reads better, and the buttons, the tab bar and the now playing bar follow. While music plays, the colours run on to the bottom of the screen, with just enough black or white over them to keep the controls readable; on pause the theme colour comes back up. The blur reads a small copy of the cover with its edges already extended, made once per album.
- **Now playing bar:** the same melt shader, drawn once per album. The cover fills the bar's left end and dissolves to the right into its own edge colours, over the glass. Those colours are dimmed on black, or lightened on white, only as far as the title needs to stay readable. The player opens out of this picture. CD mode keeps a separate thumbnail.
- **CD mode:** one more layer between the background and the glass (`Disc.kt`). It has the parts of a real CD at their real sizes: the hole, clear plastic with its moulded rings, the bare mirror with the maker's code, the print, and a clear rim. The print turns and the rainbow stays, because that belongs to the light in the room. The rainbow is calculated like on a real disc: a CD's track lies 1.6 micrometres apart and sends every colour of a lamp's light off at its own angle. That is worked out once, not per frame. A disc that turns slowly is drawn 60 times a second, a fast one 120 times. The picture behind the disc is kept while it turns, so only the disc is drawn again. Visual only: no scratching, so no extra audio engine.
- **Equalizer:** ten filters an octave apart, 31 Hz to 16 kHz, up to 12 dB each way (`Bank.kt`). Neighbouring filters overlap, so the app works out how far to turn each until the sound changes by exactly what the sliders say; the curve on screen is that calculation. It turns everything down by the highest boost first, so loud songs can't distort. Media3 skips its own sound effects for files with more than 16 bits, so the filters sit in front of Android's output instead (`ToneSink.kt`). Everything passes as 32-bit float, which holds 16 and 24 bits exactly: with the equalizer off, every sample arrives as it was.
- **Changing song:** motion follows the direction of the skip and can be interrupted by the next one. A new album slides in on a spring; a song from the same album blurs the cover and refocuses it, or gives the disc a kick. Titles, arrows and the slider move with it. In private builds Spotify's covers do the same, but only from the buttons, never from a swipe. All of it is off when the phone asks for reduced motion.
- **Corners:** continuous curves (superellipses) for buttons, cards and bars, drawn as a Compose `Shape`. The glass shader follows the same curve. Icon-only buttons stay round.
- **Themes:** colours are picked from each cover once, with one version for light and one for dark, and checked for contrast.
- **Playback:** Media3 `MediaSessionService` with ExoPlayer, for lock screen, Bluetooth and Android Auto controls. Float output stays on, or 24-bit files lose 8 bits.
- **Bit-perfect USB:** Android 14's `AudioMixerAttributes` with `MIXER_BEHAVIOR_BIT_PERFECT`. Phone makers don't have to support it, so the app asks the device and shows the real answer.
- **Library:** MediaStore plus folders the listener picks, a tag reader, and Room for playlists and favourites. Albums without a cover inside the file use the picture in their folder, then a generated cover. The first scan also reads lyrics, credits and MusicBrainz IDs, so those features don't need a second scan.
- **People:** Room tables for people, roles and songs, so one tap finds everything someone worked on.
- **Similar songs:** a background job measures each song once while the phone charges, and stores a short fingerprint. Local files only, since Spotify forbids analysing its audio.
- **Online lookups:** one shared queue that respects each service's limit, saves results, and stops when the listener turns it off. Each source sits behind an interface, so a licensed one can replace a free one.
- **Modules:** `app`, `ui-glass`, `player`, `library`, `lyrics` and `spotify` exist. `credits` and `discover` come later. Only private builds contain `spotify`; store builds compile an empty stand-in instead.

## Where the Android app stands

Started on 25 December 2026, in `android/`. Tested on two Xiaomi devices with Android 17, fast graphics chips and 120 Hz screens: a phone (1220 × 2656) and a tablet (3200 × 2136, held sideways).

**Working**

- Reads the phone's songs and albums, with covers from inside the files. Songs without an album tag stand alone with their own cover. Short clips without tags, such as voice messages, are left out.
- Plays in the background with Android's media controls. 24-bit files reach Android's mixer with all their bits; the player library's default would have cut them to 16.
- Home, Library (songs, albums, playlists), Search, Settings, album pages, the now playing bar, and the full player with queue, shuffle, repeat and favorites.
- Playlists: make, rename, reorder, delete. Favorites are the first playlist. They are stored with Android's own SQLite, not Room, which would have added a library and build time for two small tables. Each entry keeps the file's path next to its id, so a playlist is meant to survive Android renumbering the files. That part hasn't been tried.
- A menu on every song and album: play next, add to queue, add to a playlist, go to album.
- The queue comes back after the app is fully closed: same song, same second, same shuffle order, paused.
- Large libraries: tried with 3,000 songs on 250 albums, with a handle that flies through the alphabet.
- Lyrics from the listener's own files, without any network. The lines take the place of the cover, the current one is lit, and a tap jumps there. Files with a time for every word light up word by word. Translations with the same time sit under their line, and long pauses show three dots that fill up.
- In private builds, a song without any lyrics is looked up in LRCLIB as soon as its lyrics are opened, by title, artist, album and length. What comes back is kept on the phone, so each song is looked up once; one that isn't there is tried again after a week. Titles like "Artist - Song (Official Video)" are understood. "Remove, wrong song" in the menu gets rid of a mismatch for good. Songs without an artist are never sent. The listener's own lyrics, the file's and .lrc files always come first.
- Lyrics can be typed, pasted or opened from a file, timed by tapping along once, and moved earlier or later in steps of 0.1 s. The app keeps all of that in its own storage and never changes a song file.
- Wide screens: more albums per row, and bars that stay in the middle.
- The melting cover, and glass that bends what's behind it, in light and dark. The player follows the finger open and closed, and covers can be swiped.
- CD mode, off by default, with a switch in Settings and in the player's menu. It turns once in about 8 seconds. Settings also has its speed (or no spinning), the strength of the rainbow, a bare silver disc without the cover, and light that moves when the phone is tilted (off by default; the sensor only runs while the player is open). The disc takes a moment to get up to speed and to stop, rolls when you swipe to another album, and spins faster for a moment when the next song is on the same one. The bar shows a small one. In private builds it works for Spotify too.
- An equalizer for your own music, in the player's menu and in Settings: ten sliders with the curve they make, six ready-made settings, and your own setting is remembered. While it changes the sound, the player says "+ EQ" next to the file's quality.
- Settings for the look and the lyrics: the moving background, keeping the screen on while the player is open, the size of lyrics, and whether lyrics may be looked up online.
- Held sideways, a phone shows the cover or the disc beside the controls.
- The slider in the player is only a line. Under a finger a drop of clear glass grows out of it, bends the line and the cover behind it, and sinks back on release. The times follow the finger.

**Spotify, in private builds only**

- Signing in happens on Spotify's own page in the browser. Bysmuth never sees the password, keeps only an encrypted key on the phone, and forgets it when you disconnect.
- A page of its own with liked songs, playlists, saved albums and search. The Spotify app plays, Bysmuth controls it: play from a chosen song, pause, skip, seek, shuffle, repeat.
- Your own music and Spotify take turns. Starting one pauses the other, and the bar shows whichever played last.
- The player, the bar and the album and playlist pages look like the ones for your own music, with the same melting cover. Swiping the cover to change song stays off.
- Back retraces every page, one at a time, and ends at the search with its words, results and place in the list as they were. Tapping the Spotify tab again goes straight to the front page.
- Artist pages: photo, songs, albums, singles and EPs, and similar artists. They open from the search, from the artist's name in the player and on albums, and from the menu of every Spotify song. When a song has several artists, a menu asks which one. Spotify no longer gives apps an artist's top songs, so the list is what its search finds for that artist, in the search's order.
- "Discover songs" on the front page: up to 20 songs that go with three random liked songs and aren't saved yet, with the reason above them. "New songs" picks three others. "Songs like this" in a song's menu does the same for one song.
- Both come from ListenBrainz Labs, which needs no account. It gets titles of songs and albums and names of artists, nothing about the listener, and nothing it answers is stored. It is an experimental service that may change or stop. It knows little about small artists; then the app goes by the artists they make songs with, and the ones near those. An answer took up to ten seconds or so on the phone.
- Lyrics from LRCLIB, a free database. The app looks a song up only while its lyrics are open, tells LRCLIB the title, artist, album and length, and keeps the answer in memory until the app closes. Times are only used when the length matches within 3 seconds. Where the database has a time for every word, the words light up one by one. A change with "Adjust timing" is forgotten when the app closes.
- Saving a song with the + button and adding to Spotify's queue were tried by hand and work.
- Spotify's Android library ignores the position in the liked songs. Those go through Spotify's Web API instead, as a list of up to 100 songs around the one you tap.
- Spotify remembers shuffle for each list and restores it a moment after the list loads. The Shuffle button therefore checks that it is really on.
- Tried on the phone in the full-speed build: 1 late frame out of 384 while scrolling and opening the player. With the blur over the whole screen, 2,114 frames of dragging the slider, pausing, scrolling lyrics and changing song had none late. 182 MB of memory after that. The front page with suggestions, scrolling an artist's page and going back and forth: 5 late frames out of 838, all by scripted touches; memory then read 245 MB once.
- HyperOS doesn't let Bysmuth start Spotify in the background once Spotify has been closed. The Spotify page then asks to open Spotify once and come back.
- Spotify answered "busy" when asked for 50 saved albums at once. Asking for 20 at a time works.

**Not there yet**

- Tried on the phone, muted: the disc, its settings and the equalizer. No late frames in about 760 with the disc turning, and no gaps in the sound while dragging the equalizer's sliders. Still open: how the equalizer sounds to a listener, whether tilting feels right, and CD mode with Spotify playing.
- Bit-perfect output to a USB DAC: not started, and not proven. Android's mixer still sits between the app and the headphones.
- Glass and speed on a mid-range phone, and the simpler glass on Android 10 to 12: written, never run.
- The hold-to-magnify lens, folders, credits, online lyrics in store builds, and discovery for the listener's own files.
- Spotify: the notes for when something is wrong (no internet, no Spotify app, signed out) and the tablet are written but untried. So are the lyrics messages for no internet and for songs without singing, and words lighting up one by one on a Spotify song; the reading of those times is covered by a test. Mobile data use and battery haven't been measured.
- Lyrics: in time with the sound on the phone's own speaker, but not compared yet over a cable or over Bluetooth. Opening a single lyrics file has only been tried up to Android's file picker. The tablet and short, wide screens are untried too.
- Lyrics a listener adds belong to the song's place in the storage. Moving or renaming the file loses them.
- Playlists, menus and the remembered queue have been tried on both devices, but only by scripted touches, not yet by a person. Pressing play on headphones while the app is closed is written, but needs a try with real headphones.
- The tablet held upright, split screen, a screen reader and large text: not tried.

**Speed on the phone**, in the store-like build, measured while a person used it:

- 97% of frames in motion (1,871 of 1,919) kept the full 120 Hz, and Android counted one late frame. It felt smooth.
- The graphics chip needs 7 ms for a typical frame and 12 ms for the heaviest 5%, with 8.3 ms available at 120 Hz. This is a fast phone, so a mid-range one will need cheaper glass: fewer wavelengths, or a smaller picture behind it.
- While music plays with the player open, it draws about 25 frames a second. The effect on the battery hasn't been measured.
- The phone gives 120 Hz only to real touches, so speed has to be tested by hand.
- Memory: 160 to 195 MB in normal use and 142 MB in the background, about the same as the first version. The highest reading in the same script fell from 343 to 214 MB, thanks to the fix below. Keeping covers in graphics memory only moved memory around; it didn't lower the total.
- For songs without an album, the player library used to read the whole song file into memory while looking for a cover for the notification. The app now hands it a small cover instead.

**On the tablet**, with 3,000 songs and scripted touches:

- Flinging the song list, the fast scroll handle, the menus and the player ran at 120 Hz, with one to three late frames each.
- In the background the app keeps about 200 MB, because the pictures of the open screen stay loaded. Letting go of those is worth a try.

**Lyrics timing on the phone:** the player library looks at its audio only about four times a second, and Android's media connection passes that on every three seconds. Lines came up to 0.17 s apart from where they should. The app now keeps its own steady clock between those looks, and line changes stay within about 15 ms of it. Judged by ear with a song that beeps on every line, on the phone's speaker, lines then still looked slightly late, because lighting up takes time. They now start 140 ms early and look together with the sound. Headphones may add a delay of their own.

Following the song and scrolling through the lines drew 1,546 frames with 4 late ones. A paused lyrics page draws nothing.

Measure memory at every step of a script and compare the same steps. A single reading can be off by 100 MB, depending on when Android last cleaned up.

## Phases

1. **Prove the risky parts.** Glass over a scrolling list, the melting cover with glass on top, and bit-perfect output to a USB DAC. The first two are proven on one fast phone; a mid-range phone and the DAC are still open. Done when both screens hold the display's refresh rate on a mid-range phone, and the DAC reports the file's own sample rate.
2. **A player you can live with.** Library scan, albums, songs, search, queue, background playback, lock screen, gapless.
3. **The melt and the glass.** Full Now Playing screen, gestures, themes, tab bar lens, mini player.
4. **Lyrics and credits from files.** Timed lyrics view, tap to jump, the nudge control, the credits sheet and people pages. No network. Done when lyrics stay in time over a cable and over Bluetooth.
5. **Sound.** Output detection, the signal report, ReplayGain. The equalizer was built early, on 25 December 2026.
6. **Online lookups and discovery.** LRCLIB or a licensed lyrics source, MusicBrainz credits, forgotten songs, similar songs, new releases, previews.
7. **Spotify private beta.** App Remote, plain controls, links back to Spotify. Built early, on 25 December 2026. Still needed before anyone else uses it: a privacy policy, terms of use, and adding each person by name at developer.spotify.com.
8. **Release.** Accessibility, battery, tablets and foldables, Play Store.

## Main risks

| Risk | Plan |
|---|---|
| Glass drains the battery or drops frames | Measure in phase 1. Redraw only when something behind the glass moves. Drop to fewer wavelengths on slow phones |
| Text on glass becomes hard to read | Keep a tint under text, fade the cover before it reaches the song title, and follow the system's high contrast setting |
| The look sits too close to Apple's | This is closer now that the square cover is the default. Use our own icons, type and motion before release, and give the melting cover a character of its own |
| Lyrics shown without permission | Ship with lyrics from the listener's files. Add an online source for the store release only once its licence is clear |
| Lyrics drift out of time over Bluetooth | Measure the real delay in phase 4, and keep the nudge control |
| Credits or suggestions are wrong or missing | Show the source, ask when a match is uncertain, and let the listener correct it |
| Free services change or close | Save results on the phone, and keep every offline feature working without them |
| Spotify denies extended access | The app is complete without it |

## Open questions

1. Paid, or with ads? Then Spotify streaming is out, and MusicBrainz asks for a paid plan: from $100 a month for popular mobile apps and small companies, free for open-source projects.
2. Oldest Android version: 13 gives everyone real glass, 10 reaches more phones. It is 10 for now.
3. Lyrics in a store release: only from the listener's own files, or also from a licensed online source that costs money?
4. Should discovery bring up music in the listener's own library first, as planned here, or mainly new music?

## Sources

- [Spotify Developer Policy](https://developer.spotify.com/policy)
- [Spotify design guidelines](https://developer.spotify.com/documentation/design)
- [Spotify developer access update, February 2026](https://developer.spotify.com/blog/2026-02-06-update-on-developer-access-and-platform-security)
- [Spotify extended access criteria](https://developer.spotify.com/blog/2025-04-15-updating-the-criteria-for-web-api-extended-access)
- [Spotify App Remote library](https://spotify.github.io/android-sdk/app-remote-lib)
- [Android preferred mixer attributes](https://source.android.com/docs/core/audio/preferred-mixer-attr)
- [Spotify Web API changes, November 2024](https://developer.spotify.com/blog/2024-11-27-changes-to-the-web-api)
- [Spotify Web API changelog, February 2026](https://developer.spotify.com/documentation/web-api/references/changes/february-2026)
- [LRCLIB API documentation](https://lrclib.net/docs)
- [MusicBrainz API](https://musicbrainz.org/doc/MusicBrainz_API), [credit types](https://musicbrainz.org/relationships/artist-recording) and [data licence](https://musicbrainz.org/doc/About/Data_License)
- [MetaBrainz plans](https://metabrainz.org/supporters/account-type)
- [ListenBrainz new releases and radio](https://listenbrainz.readthedocs.io/en/latest/users/api/misc.html) and [recommendations](https://listenbrainz.readthedocs.io/en/latest/users/api/recommendation.html)
- [Apple search service](https://performance-partners.apple.com/search-api)
- [Last.fm API terms](https://www.last.fm/api/tos)

Not yet checked: what Musixmatch and LyricFind charge, whether ListenBrainz has its own terms for commercial apps, how Media3 behaves with bit-perfect output, and glass frame rates on a mid-range phone.
