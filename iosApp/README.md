# BitChord for iOS (experimental)

This is an independent SwiftUI prototype, not a port of the full Android app.
It includes a guest YouTube Music search screen, an experimental stream resolver,
and basic AVPlayer controls. Sign-in, synced YouTube Music library, the full Android lyrics and download
systems, Android AutoMix, USB bit-perfect output and the Android playback stack
are not ported. Basic experimental lyrics and foreground offline downloads are
implemented independently. Basic automatic queue advancement is experimental.

**Status:** neither the Xcode build nor the app has been tested on macOS or an
actual iPhone. The unofficial Innertube API may change or require credentials,
proof tokens, or signature deciphering. Many tracks may not play; streams with
no directly usable MP4 URL are reported as unavailable. This prototype does not
provide feature parity or guarantee App Store acceptance. Background audio and
remote controls need device testing as well.

## Codemagic development IPA

1. Commit and push this branch, add the repository to Codemagic, and scan the
   branch for `codemagic.yaml`.
2. Create an Apple Developer App ID with a unique bundle identifier you own.
   Replace `com.music.bitchord.ios` in **both** `codemagic.yaml` and the Debug
   and Release build settings in `iosApp/BitChordIOS.xcodeproj/project.pbxproj`.
3. In Codemagic team settings, upload or fetch an Apple Development certificate
   **with its private key** and a matching development provisioning profile.
   The profile must include the target device's UDID. See the [Codemagic iOS
   signing guide](https://docs.codemagic.io/yaml-quick-start/building-a-native-ios-app/).
4. Run **iOS IPA (development)**. If archive and signing succeed, download
   `build/ios/ipa/*.ipa` from build artifacts. This workflow does not upload
   to TestFlight. TestFlight requires an App Store distribution profile and
   certificate and an `app_store` distribution workflow instead.

The current environment has no Xcode, so the first Codemagic run is necessary
to verify compilation, signing, exporting, and runtime behaviour. A paid Apple
Developer Program membership is normally needed for Codemagic provisioning;
free personal-team signing is not the workflow configured here.

## Local build

On macOS, open `BitChordIOS.xcodeproj` in Xcode, select a team and a unique
bundle ID, and run on an iOS 16+ device. No third-party Swift packages are used.

## Experimental transition settings

In Now Playing, open the song’s **⋯ → AutoMix／編輯轉場（實驗性）** to enable a 2–12 second
volume crossfade and choose a linear or equal-power curve. Pair settings persist
on the device. The next stream is prepared in advance; if it is unavailable
or not ready, playback falls back to normal advancement. Seeking or changing
settings cancels an in-progress crossfade. This is an initial prototype, not
Android AutoMix or the pictured waveform editor: it has no key detection, EQ or effects. An approximate manual-cue audio preview is available. Experimental BPM sync attempts whole-track rhythm and energy analysis
and may fall back to an ordinary fade. Waveform markers can select the
current fade start and next song start within the displayed segments. The editor
attempts to decode and display short waveform segments; protected or unsupported
remote streams may show an unavailable message. Pair settings are
keyed by track IDs, so repeated occurrences of the same pair share settings. Two-player audio, interruptions, remote controls, and background
behaviour require testing on an iPhone; crossfades are not guaranteed to be
sample-accurate, especially while buffering.

## iPad layout status

The prototype has a guest home feed, search, local library, now-playing and
initial guest browse pages. The guest pages show only the data parsed from the
first response; their artwork and navigation still require device validation. Now Playing fills the available app window with an adaptive
background and larger artwork. Wide iPad windows use side-by-side artwork and
controls; narrow windows and accessibility text sizes use a scrollable vertical
layout. The tab bar and system controls remain available; this does not force
full-screen-only mode or disable Split View. Test on iPad simulators and devices
in portrait and landscape, including Split View, large Dynamic Type, artwork,
video, sheets and safe-area insets. No iPad layout has yet been built or device-tested.

## GitHub Actions: unsigned IPA (no paid developer account)

The **iOS unsigned IPA** workflow builds an iPhoneOS app without signing and
packages it as `BitChord-unsigned.ipa`. Open GitHub → Actions → **iOS unsigned
IPA** → **Run workflow**, select the branch containing the workflow, and run
it. When successful, download **BitChord-unsigned-ipa** from the run's
Artifacts section, then extract the downloaded ZIP to obtain the IPA.

This IPA is **not installable directly**: it must be signed with an Apple ID
using a compatible sideloading tool (such as AltStore or SideStore). Free
Apple ID signing has limitations, including a typically seven-day expiry and
periodic refresh. Consult the sideload tool's instructions; do not send your
Apple ID password or signing credentials to this repository or in chat.
GitHub Actions must be enabled for the repository and may incur usage charges
or be unavailable when the account's macOS runner quota is exhausted. The
first run must verify whether this experimental app compiles; this workflow
does not guarantee functional playback or App Store distribution.

## Codemagic unsigned IPA

To build without a provisioning profile, scan this branch in Codemagic and
select **iOS IPA (unsigned)**, not the development-signing workflow. The
resulting `BitChord-unsigned.ipa` is an unsigned device build and still requires
signing with a compatible sideloading tool before it can be installed. Like the
GitHub Actions workflow, the first Codemagic run must verify compilation.

The transition editor also shows a diagram of the selected volume curves and
the current and next track. The diagram is not a waveform, and changes are saved for the currently selected song pair.

Cue-point markers require successfully decoded waveforms. Playback seeks the next
stream before transitioning; an unsupported or failed seek falls back to normal
advancement. Cue timing, remote stream access and transitions need device testing.

## Experimental BPM synchronization

Enable **Automatic BPM sync** for the current track pair and save. The app
attempts to decode both complete tracks (15 seconds to 10 minutes each), using
20 ms energy windows to estimate BPM, phase, and coarse energy changes. It
prefers a nearby energy change and adjusts the next track's speed by at most
8% during the fade. Analysis uses network data and battery, and long tracks,
protected or unsupported streams, partial decoding, uncertain rhythm, late
results, and unsuccessful seeking fall back to regular playback. Manual cue
points take precedence. These energy changes are not semantic sections such as
verse, chorus or a vocal-free passage. BPM is estimated globally, while beat
phase is estimated again near each transition; tempo drift can still cause errors. The algorithm can make mistakes and is not a port of the Android
AutoMix ML pipeline. Device testing with real tracks and interruptions is still
required; this does not guarantee Spotify-equivalent transitions.
## Experimental Apple Music motion artwork

Now Playing attempts to find Apple Music motion artwork for an exact matching
song and artist, using the same unofficial web-catalog technique as Android.
A matching video plays silently on the foreground Now Playing screen; when the
match or video is unavailable, the still artwork remains. Apple may change or
restrict this API; not every song has an animated cover. Search terms (song and
artist) are sent to Apple. This feature has not been tested against the live
Apple Music service or on an iPad.

Lock Screen / Control Center always receive a static thumbnail when available.
On iOS/iPadOS 26 and newer the app also attempts to prepare a locally playable
video and register it using Apple's animated artwork API. It checks the device's
supported square/portrait artwork keys and only registers matching aspect ratios.
If Apple artwork is unavailable, the remote HLS stream cannot be exported to a
local MP4, or the system does not support that variant, the static image remains.
The system decides when to animate (for example, Reduce Motion and Low Power
Mode may show the still preview). The downloaded video is cached and old files
are cleaned at a later launch. Apple Music lookup, HLS export, the actual lock
screen layout on iPhone/iPad, and the whole feature require device testing; no
animated lock-screen result is guaranteed.

The playback controller checks incoming playback before lowering outgoing audio;
if it stalls or misses the estimated beat, it returns to normal playback rather
than fading into silence. Timing uses periodic AVPlayer callbacks, not an
AVAudioEngine sample clock, so it is not sample-accurate. On a macOS/Xcode host,
run `iosApp/tests/run-beat-tests.sh` for synthetic estimator sanity checks;
real-device tests remain necessary.

## Experimental video playback

Now Playing can switch between audio and a progressive MP4 video stream for
**the same YouTube item**, if one is offered. It keeps the approximate playback
position; the existing cover animation returns in audio mode. Switching does
not yet find a separate official music-video version as Android does, and there
is no alignment for differing video/audio edits. Some streams require
ciphering, tokens or formats not supported here; a video can be unavailable or
fail after loading. Playback and switching have not yet been built or tested on
an iOS device. The queue advances using audio mode. Apple lock-screen artwork
and waveform settings remain independent of this feature.

## Experimental queue editing

Search results have a menu to play a song next or add it to the end. Now
Playing opens a queue sheet where upcoming entries can be selected, removed,
or reordered, including duplicate tracks. Changing the next song cancels and
re-prepares the experimental transition; editing is disabled while a transition
or video switch is in progress. The queue is in memory only and is not a synced
playlist. This UI and playback behavior still need Xcode and device testing.


## Device-only library

The Library tab stores local favorites and user-created playlists in app data.
Use a song's options menu in Search, Now Playing or Library to favorite it or
add it to a local playlist. Open a playlist to play its songs; swipe to remove
songs or delete a playlist. Duplicate songs are not added to the same playlist.
These are metadata references, not downloaded audio: playback still needs a
network connection. They do not sync with YouTube Music, other devices, or
Android, and uninstalling the app can remove them. If saved data cannot be
decoded, editing is disabled rather than overwriting it. This feature has not
been compiled or tested on a device.

## Experimental lyrics

The Now Playing Lyrics button searches LRCLIB when opened, sending the current
song title and artist to that service. It displays line-synced LRC when an exact
normalized title/artist match is found (and duration is within 10 seconds if
known), otherwise plain lyrics if available. Tap a timed line to seek. Matches
may be missing or incorrect, and no word-by-word timing, provider selection, or offline lyrics are implemented. LRCLIB is a third-party service;
network availability and matching vary. This has not been compiled or tested on
a device.


### Traditional Chinese lyrics translation

Opening lyrics automatically attempts a Traditional Chinese translation of each
nonempty line. The original stays visible, with timed lyrics retaining their
original timestamps. Use the translation button to turn this off or retry.
Lyric text is sent to Google's unofficial translation endpoint, like Android;
only enabling/opening lyrics starts these requests. Requests run over the
network, with repeated lines reused during the request. Rate limits, missing
lyrics, connectivity and third-party service changes can prevent or partially
prevent translation; the original remains visible. No translation is guaranteed
for every track. This code has not been built or tested on a device.


Translation results appear progressively. A small in-memory cache avoids
retranslating repeated lines while the lyrics sheet remains open. Requests use
short network timeouts; work stops after a 45-second scheduling budget or two
consecutive fully failed batches, then offers a retry for missing lines. An
already-running batch can take longer than the scheduling budget, and system
network behavior still needs testing. Reopening the sheet discards this cache.
Lyrics lookup also offers a retry. Exact matching can fail for differing song or
artist metadata; translation cannot run without retrieved lyrics.

## Experimental sleep timer

Now Playing offers a timed stop (5–120 minutes) or stop after the current
song. The latter prevents automatic crossfade into the next track; manually
changing tracks makes the newly selected track the current one. Timed stops use
a wall-clock deadline, including time spent paused. When the app is suspended,
iOS may delay the timer until the process runs again; the deadline is also
checked when the app returns to the foreground. The timer is not restored after
app termination, has no fade-out, and needs background/device testing.

## Experimental addon quality lookup

Now Playing → **Addon audio quality** accepts one trusted HTTPS addon root or
`manifest.json` URL for the current sheet, with no query or URL credentials;
the address is not saved. It sends the current song title and artist to that
server. It reads an addon manifest, quality options and defaults, searches, and
shows candidates whose title, artist and duration match strictly. Choose a
candidate to request its stream. The app checks for an audio track and matching
duration, and tries to restore the prior item if the new player item fails or
is not ready within 10 seconds. Returning to YouTube restarts the song.

This is a **partial manual port**, not Android's automatic source ranking or
mid-play quality upgrade. It supports only JSON addon servers, not JavaScript
module indexes; requires a reachable HTTPS manifest; refuses addons declaring
BitChord device authentication or lossless-output checks, encrypted streams,
and DASH. Direct URLs, formats and manifest settings vary by addon; iOS AVPlayer
may not support a returned stream. Server quality labels are unverified and an
exact metadata match does not prove identical audio or genuine lossless
provenance. No addon stream is used for downloads. The next song goes back to
YouTube. Network calls and stream validation have timeouts, but OS/network
behavior, late playback failures, and third-party service compatibility require
real-device testing. Do not enter addon URLs containing secrets in logs or
share them with others.

## Experimental repeat controls

Now Playing cycles through repeat off, repeat queue and repeat one. Repeat one
replays the current player item without crossfading; repeat queue advances from
the last queue item back to the first using ordinary loading (no wraparound
crossfade). Stop-after-current-track takes precedence over repeating. The
setting persists but the queue itself does not. This has not been built or
tested on a device, including interruptions and stream expiry.

## Experimental playback speed

Now Playing offers 0.5×, 0.75×, 1×, 1.25×, 1.5× and 2×. The chosen speed
lasts for the current app session and is applied when playback resumes or the
track changes. AutoMix/crossfade preparation is paused at speeds other than 1×;
returning to 1× re-enables the existing transition settings. Supported rates and
pitch behavior depend on the stream and AVPlayer. Lock-screen rate display,
video, background playback, addon streams and transitions need device testing.

### Pitch behavior

Now Playing offers pitch-preserving speed changes or varispeed, where slowing
down lowers the pitch and speeding up raises it like a record player. This is
not independent pitch control: at 1× the varispeed mode does not transpose the
song. The setting lasts for the current app session. Pitch preservation is an
attempt and can introduce artifacts; AVPlayer support and switching while
playing, plus video and addon streams, require device testing.

## Global Settings

Home → Settings exposes the implemented repeat mode, session playback speed
and pitch behavior, sleep timer, global crossfade defaults, Traditional Chinese
lyrics translation, and foreground motion artwork display. Song-pair settings
in Edit transition override the global crossfade defaults. Translation and the
foreground-artwork display switch persist; the artwork switch does not disable
Apple lookup or iOS lock-screen animated artwork. Speed and pitch mode are
session-only. This is not feature parity with Android Settings: sign-in, automatic downloads, download quality, source management and many other settings are still absent. The
settings screen and its bindings need compilation and testing on iPhone/iPad,
including rotations, Split View and accessibility text sizes.

## Device-only recent playback

Library → 最近播放 shows up to 100 distinct songs, ordered by most recent
recorded playback; tap a row to play it, swipe to remove it, or clear all after
confirmation. A track is recorded when the active AVPlayer reports that it is
playing. Repeated status notifications for the most recent track are ignored,
so resuming or repeating the same most-recent track does not update its time.
Settings → 你的資料 can disable new recording; existing entries remain until
removed. The history is saved separately from favorites and playlists, is not a
count of listening time or a YouTube Music synced history, and does not download
songs. The migration, playback observation, privacy switch, and deletion need
Xcode and device testing, including crossfades and buffering.

Local playlist details support renaming, moving and removing songs, playing in
playlist order, and making a one-time shuffled playback queue. Shuffle does not
change the saved playlist or create a persistent shuffle mode. Editing a
playlist does not modify a queue already playing. Playlists remain device-only,
are not downloaded audio, and are not synced. These editing and playback flows
still require Xcode and device testing.

## Search filters and local backup

Search can filter results to songs or videos using the YouTube Music guest
search parameters. Selecting a video result still starts the audio stream; use
Show video if a progressive video stream is available. This does not implement
Android's automatic official audio/video pairing. Searches cancel prior requests
and use a 15-second request timeout; the unofficial service and parsers can
change and are not guaranteed to return playable results.

Queue → 隨機排列接下來的歌曲 shuffles only the upcoming queue once, keeping
the current song and history in place. It is not a persistent shuffle mode.
Changing the next song cancels and re-prepares any transition.

Settings can export or restore a JSON backup of **local** favorites, playlists
and recent playback. It contains titles and listening history: store it
privately. It does not include audio files, account credentials, settings,
AutoMix pairs, or Android backups. Imports are capped at 5 MB, require
confirmation, validate the schema, and replace these three local datasets;
export a backup first. File-provider reading, validation, restoration and the
search/queue UI have not been compiled or device-tested.


## Experimental foreground offline downloads

Use a song's options menu → 下載供離線播放, then open Library → 已下載 to see
progress, cancel, play or remove it. The app attempts to download a directly
resolvable HTTPS MP4 stream for a YouTube item and validates that the saved
file has a playable audio track before registering it. Audio-only is preferred,
but a combined audio/video stream may be selected as a fallback. Playback and
waveform analysis prefer the saved file when present; if the file is missing,
they try the network. If a saved file becomes corrupt, remove the download to
retry online. Deleting a file currently in use may interrupt playback.

Downloads run one at a time in a **foreground** URLSession; iOS suspension,
force-quit, network failure, proof tokens, encrypted/ciphered streams, HLS,
expiring URLs, unsupported codecs or source restrictions can prevent or
interrupt them. Progress aborts transfers exceeding 200 MB, although temporary
files may briefly exceed the limit; downloads use storage and possibly mobile
data. Files are stored in Application Support, excluded from iCloud backup,
and removed when the app is uninstalled. JSON library backups do not include
audio. Users are responsible for the service's terms and their rights to save
content. No automatic retry, background download, quality picker, addon
download, metadata embedding or DRM support is implemented. This feature has
not been compiled or tested on an iPhone/iPad; do not rely on it for offline
travel until it has been tested in airplane mode.


## Experimental guest browsing

Home uses the unauthenticated YouTube Music home browse endpoint. Search can
filter albums, artists and playlists, as well as tracks and videos. Initial
browse pages show parsed songs and other browseable cards; tapping a song starts
a queue from the songs parsed on that page. This is not a signed-in home or
library, may include recommendations mixed with tracks, and does not yet load
continuations, editing, account favorites, or guaranteed complete album/playlist
track lists. Innertube is unofficial and can change or reject requests. Parser
fixtures can be run on a Mac with `iosApp/tests/run-browse-tests.sh`; neither
those tests nor the UI have been run here. Device, network, rotation and iPad
Split View testing remain necessary.


## Experimental transition audio preview

In Edit transition, enable crossfade and tap 試聽轉場 to audition the current
and next song at the selected manual cues and volume curve. It pauses normal
playback, which remains paused until manually resumed. Preview stops when the
sheet closes, the app backgrounds, the track or editor settings change, normal
playback resumes, buffering stalls, or the sleep timer expires. A 15-second
preparation watchdog cancels loading if possible.

This is a separate approximate 1× preview, not the production AutoMix engine:
it does not preview automatic BPM/phase matching, EQ, effects, playback speed,
or addon source playback. Two independently buffered AVPlayers are not
sample-accurate and the preview may differ from the eventual transition. It
uses downloaded audio when present, otherwise resolves network streams. It has
not been built or device-tested; audio interruptions, seek completion, timer
behavior and iPad layout need verification.

## Android-style navigation (work in progress)

The iOS shell now docks a mini-player above the navigation and opens the full
player from it, with settings accessible from the home toolbar. This is an
initial adaptation of Android's navigation, not a pixel-identical port: Android's
Radio tab, scroll-responsive glass bar, and many player, search and
settings layouts and features have not yet been ported. The iOS layout has not
been compiled or tested on devices.

The player now groups transport, favorite, lyrics and queue controls in a more
Android-like layout; other actions are in the ⋯ menu beside the song title. Search filters use
horizontal chips and settings are grouped into supported categories. Shuffle is
a one-time rearrangement of upcoming tracks, not Android's persistent shuffle
mode. These are UI adaptations using existing iOS functionality, not full Android
feature or visual parity; they still require an Xcode build and device testing.


The Explore tab is an initial guest-only port of Android's moods-and-genres
navigation. It loads the first grid from YouTube Music and passes category browse
parameters through to the existing guest browser. Artwork, complete shelf
structure, continuations, personalization and Android's full Explore behavior
are not yet implemented. The endpoint and category pages may change or fail;
synthetic parser fixtures are in `tests/BrowseParsingTests.swift` and require
macOS/Xcode to run.


Settings include a category search and a Downloads category linking to the
existing offline manager. Search matches category names and keywords, not each
individual setting. Download is still foreground/manual only; there are no
strict Wi-Fi-only, quality, background or automatic download controls. No Xcode build
or device test has been performed for these settings changes.


Settings → 下載 offers an optional network restriction for new downloads:
both the stream-URL request and file transfer use URLSession configurations
that disallow cellular and networks iOS classifies as expensive. This allows
other non-expensive networks such as Ethernet; it is not a strict Wi-Fi-only
interface check, and the system's network classification may differ from the
user's billing plan. Changing the setting does not alter an in-progress download.
With no allowed network a download may fail and must be retried manually. The
setting does not restrict browsing, playback, artwork or lyrics traffic.

Settings → 外觀 adds system/light/dark appearance, saved locally and applied
to the app. A synthetic configuration test is available via
`iosApp/tests/run-download-policy-tests.sh` on macOS/Xcode. It has not been run;
real Wi-Fi/cellular transitions, VPNs, redirects, cancellation, and appearance
on iPhone/iPad still need device tests.
