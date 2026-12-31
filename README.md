# Beats, Advanced Rhythm Game — modern Android port

> **Unofficial port, made using AI.** The changes in this version were written
> with Claude (Anthropic's AI model), directed by the repository owner. It is
> not made or endorsed by Keripo or the other original authors. The original
> game and its credits are at https://github.com/Keripo/Beats.

A port of Keripo's open-source StepMania-style game (version 1.7.5b, from
https://github.com/Keripo/Beats, Modified BSD licence — see `LICENSE` and
`README-original.md`) so that it builds with current tools and installs on
modern Android phones.

**Status: builds with `assembleDebug` and has been run on one
Android 16 phone with a 90 Hz screen.** Checked there: sample songs
install, a full song plays at about 90 fps with the chart within 8 ms of the
music player's position to the end, the pause menu in portrait and landscape,
switching apps during a song, the song list and its search, the Sound Delay
screen with simulated taps, the original player as fallback, and (in the build
before these screens were added) song pack import. Not checked: the "Folders"
button in the song list, the release notes screen, Bluetooth headphones, sound
latency by ear, other phones, 120/144 Hz screens, Android versions other than
16, OGG songs and osu! packs.

Gameplay code (chart parsing, timing windows, scoring, note logic) is the
original, unchanged.

## Download

Get the APK from the
[latest release](https://github.com/AnimusXov/Beats-modern/releases/latest) and
open it on the phone (Android 5 or newer). If the original Beats is installed,
uninstall it first.

## Build

Either:

- **Android Studio** — open this folder, let it sync, then Run (or
  Build > Build APK). Needs JDK 17+, which Android Studio bundles.
- **Command line** — `./gradlew assembleDebug`; the APK lands in
  `app/build/outputs/apk/debug/app-debug.apk`.
- **No PC** — push this folder to a GitHub repository. The included workflow
  (`.github/workflows/build.yml`) builds the APK on every push; download it
  from the run's "Artifacts" section and install it on the phone.

## What changed from the original

| Area | Original | Port |
|---|---|---|
| Build | Eclipse/ADT, target API 19 | Gradle 8.9 + Android Gradle Plugin 8.7.3, min API 21 (Android 5), target/compile API 35 (Android 15) |
| Analytics | Localytics SDK reporting usage events | Removed; `ToolsTracker` only writes to logcat |
| Haptics | Immersion UHL library (32-bit native code) | Removed; standard system vibrator only |
| Storage | `/sdcard/Beats`, needs storage permission | `Android/data/com.beatsportable.beats/files/Beats`, no permission needed |
| Song packs | Opened by file path | "Download songs" now offers a file picker; "Open with Beats" accepts `content://` links |
| Update check | Polled beatsportable.com on every launch | Disabled |
| Manifest | No `exported` flags | `exported` set on every activity; credits screen opened by explicit intent |
| Unzip | Trusted entry names | Skips entries containing `..` path segments |

## Display and timing changes (second pass)

| Area | Original | Port |
|---|---|---|
| Crash fix | `Canvas.clipRect(..., Op.REPLACE)` every frame | That call throws on Android 9+; clips now use save/restore with the same result |
| Refresh rate | Whatever the system gave (60 Hz) | Requests the panel's fastest mode (90/120/144 Hz) for the game screen |
| Renderer | CPU-drawn SurfaceView (the "auto" test never chose the GPU) | "Hardware acceleration: Auto" draws the SurfaceView on the GPU on Android 8+; "Off" is the original CPU path, "On" the original View path |
| Lead-in countdown | One step per drawn frame, so 1.5x faster at 90 Hz, 2x at 120 Hz | Tied to the clock; identical to the original at 60 Hz |
| Music sync at song start | One step per drawn frame, so the sync period was shorter on faster screens | One step per 17 ms of clock time; same duration at every refresh rate |
| Back during a song | Exited immediately | First Back opens a pause menu (resume, restart, quit), second Back exits; after the song ends, one Back exits |
| Game logic rate | Fixed 17 ms steps | Unchanged, so judging and scoring do not depend on refresh rate |
| Arrow positions | Computed from the clock every drawn frame | Unchanged, which is what makes scrolling smoother at higher refresh rates |
| Fall speed | Fixed pixels per millisecond | Scaled by screen width / 480 so spacing looks as it did on phones of the time (see below) |
| Screen size | Deprecated `Display.getHeight()` minus a guessed status bar | Real window size minus system bars and camera cutout, corrected after layout if needed |
| Edge-to-edge (Android 15+) | — | Every screen pads itself clear of the status bar, navigation bar and cutout |
| Screen orientation | Rotatable by default | Portrait by default; Landscape and Rotatable are still in Settings |
| Fullscreen setting | Hid the status bar | Also hides the navigation bar (swipe from an edge to bring it back) |
| FPS counter | Running average ignored anything over 99 | Raised so 120 Hz readings are counted |

**Fall speed is a judgement call.** The original moved arrows a fixed number of
pixels per millisecond, so on a 1080-pixel-wide screen they would crawl and
overlap. The port scales by `screen width / 480`, 480 being the common width
when Beats was current. If it feels off, change the factor in
`Tools.fallSpeedScale()` or use the in-game speed multiplier.

## Music, menus and songs (third pass)

| Area | Original | Port |
|---|---|---|
| Music player | `MediaPlayer`, whose position is approximate | `MusicTrackPlayer` decodes the file itself and reads the position from the audio hardware clock. Files it can't play fall back to `MediaPlayer`; *Settings > Precise Music Player > Off* always uses `MediaPlayer` |
| Music sync | Corrected only at the start and after a pause | Also checked four times a second for the whole song; differences over 3 ms are removed in steps of at most 2 ms, so arrows don't jump |
| Sound delay | Music Offset picked from a list | *Settings > Sound Delay* measures it by tapping along to a click, and saves it as Music Offset |
| Select song | Folder browser | List with pictures, search and best score for the selected difficulty. The folder browser is behind the "Folders" button |
| Release notes | Described usage tracking | States that nothing is collected |

Music Offset is one value for every output. Measure again after switching
between the speaker and Bluetooth headphones.

## Adding songs

1. Download a StepMania pack (`.zip` / `.smzip`) or osu! beatmap (`.osz`) to the phone.
2. In Beats tap **Download songs > Pick file** and choose it, or use
   "Open with > Beats" from your file manager.
3. Tap **Select song** and pick it from the list.

The bundled sample pack installs itself on first launch.

## Known limits

- Refresh rates above 90 Hz are supported in code but have not been tested on
  a real 120/144 Hz screen.
- Screen-size maths is the original (designed around 320x480 and scaled up);
  very tall screens may show uneven spacing.
- `http://` links are allowed (`usesCleartextTraffic`) because the original
  song sites are not on HTTPS.
