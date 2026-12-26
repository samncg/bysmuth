# Bysmuth for Android

Open this folder in Android Studio, or build from a terminal with Java 17 and `ANDROID_HOME` pointing to your Android SDK:

    ./gradlew :app:installDebug         # for development
    ./gradlew :app:installMeasure       # as fast as a store build, for judging speed

- `app`: the screens. `ui-glass`: the glass, the melting cover and the CD. `library`: songs, covers and playlists. `player`: playback and the remembered queue. `lyrics`: reads lyrics from song files and `.lrc` files, and keeps the listener's own. `spotify`: controls the Spotify app, in private builds only (see below).
- `./gradlew :lyrics:testDebugUnitTest :player:testDebugUnitTest` checks the lyrics reader against small sample files of every kind, the clock that keeps the lines in time, and the equalizer: that each band does what its slider says, that nothing distorts, and that nothing changes while it is off.
- Versions are held back on purpose: Android Studio 2024.3 opens projects up to Android Gradle Plugin 8.9.
- `app/src/debug/.../Driver.kt` plays touches into the app over USB, for phones that block `adb shell input`. It is left out of release builds. Its `songs 5000` step shows made-up songs, for trying a large library. `turn 1` puts the app sideways, and `turn 0` leaves that to the phone again.

## Spotify

Only the private builds contain Spotify: `debug` and `measure`, the ones you make for yourself. Please don't pass them on. It lives in the `spotify` module and in `app/src/spotify`; store builds get the empty stand-ins in `app/src/store`, and no internet access.

- The Spotify app plays the music. Bysmuth controls it with Spotify's Android library 0.8.0, which is not on Maven and therefore sits in `spotify/sdk` (Apache License 2.0, from github.com/spotify/android-sdk). Playlists, saved music and search come from Spotify's Web API.
- To build it, register an app at developer.spotify.com (needs Premium) with the redirect address `bysmuth://callback`, the package `app.bysmuth.debug` and the SHA-1 fingerprint of your debug key. Put its client ID in `local.properties`: `spotify.clientId=...`. Without one, the app builds and hides everything about Spotify. Git ignores that file. The client secret is never needed.
- Show the fingerprint with `keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android`.
- What Spotify allows and forbids is in `../PLAN.md`. The most important rules for the screens: whole, unaltered covers with nothing on top, no gestures for playback, Spotify's logo in black or white, and nothing stored. Lyrics from lrclib.net, also for the listener's own songs, exist in private builds only, because LRCLIB doesn't say whether a store app may show them. Private builds break Spotify's rules on purpose in three places: the player, the bar and the pages of albums, playlists and artists melt the cover; the player shows lyrics from lrclib.net, which gets the song's title, artist, album and length; and song suggestions and similar artists come from labs.api.listenbrainz.org, which gets titles, album titles and names of artists. That last one needs no key, but is experimental and may change (`Discovery.kt`).
- `./gradlew :spotify:testDebugUnitTest` checks how answers from Spotify and LRCLIB are read, and how suggestions are put together.
