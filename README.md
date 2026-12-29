# Marquee for Android

A native Plex client for Android tablets and phones: the Android sibling of
[Marquee for iPhone](https://github.com/nphil/marquee-ios). It shares the iPhone app's Swift core
(MarqueeCore, in the `core` submodule) and draws its own Material 3 Expressive interface in Jetpack
Compose.

How it works and what is open: [docs/PLAN.md](docs/PLAN.md). Building and contributing: [AGENTS.md](AGENTS.md).

Home, Movies, TV Shows, Discover and Live TV are the main places: a bar on a phone, a rail on a
tablet, which adds the Watchlist and Saved (titles kept on the device). Search, Refine and Moods
stand together at the top of Movies, TV Shows and Discover. With a Seerr server set up in Settings, Discover shows
what can be added to the Plex library, downloads it, and follows it until it can be played; Radarr,
Sonarr, NZBGet and MDBList are optional and add detail. Every service is off until it is set up.

Settings offers Soft, Hard and Blur headers, and an option to hide scroll indicators without
hiding the A–Z rail of Movies and TV Shows. Under Posters sets the title, details and library sort
value separately for each Plex profile.

## AirPlay video

The Android sender uses [Airkast 0.6.0](https://github.com/aivanyuk/airkast/tree/0.6.0)
under Apache 2.0. The receiver must advertise AirPlay 2 video, allow the sender on its network,
and reach the Plex server. Marquee supports direct H.264/AAC MP4 playback; it does not send
Plex's HLS conversions because LG's AirPlay web player requires cross-origin headers on
the playlist and segments. Subtitles and audio-track switching are not available on this file path.

[Airkast's hardware checks](https://github.com/aivanyuk/airkast/blob/0.6.0/docs/compatibility.md#checked)
cover an LG OLED CX with or without a PIN and a Mac set to allow AirPlay from the same network.
AirPlay 1 devices, audio-only receivers, and receivers restricted to the owner's Apple Account
are not supported. Apple TV and other AirPlay 2 displays need hardware verification.

The older Connect SDK sender uses legacy video commands; the LG CX does not accept them.
Physical acceptance needs an Android device, an LG CX, and a test Plex server with an
unprotected H.264/AAC MP4. It checks discovery, the receiver's on-screen PIN, actual video
at the resume position, seek, pause and disconnect back to the phone.

## Install

Add this repository to [Obtainium](https://github.com/ImranR98/Obtainium):
`https://github.com/nphil/marquee-android`. Each push to `main` that changes more than docs publishes a signed APK as a release (arm64, Android 10 or later).

## Clone

```sh
git clone --recurse-submodules https://github.com/nphil/marquee-android.git
```
