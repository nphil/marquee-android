# Playback on Android

The contract is `docs/PLAYBACK-STATES.md` in the marquee-ios repository (the same file ships in `core/docs`): the
states a title can be in, who may change each, and the fixture families every platform replays. This page names what
owns each part on Android and where Android differs.

## Owners

| Part | Owner |
| --- | --- |
| Decisions (close, titleEnd, recovery, intent, checkpoint) | `TitleMachine` in `playback/TitleMachine.kt`: state and events in, actions out, no Android types, unit tested on a fake clock |
| Running the actions, engine, cast, reports | `PlayerModel` |
| Backoff budget | `StreamReconnect` |
| Which errors heal | `healPlan` |
| Where the picture is (full screen, mini, PiP, background) | `PlayerDock`, `DockMotion`, `BackgroundPlaybackEffect`: presentation only, never an event that closes |
| M-Ray's reports and what the pause screen shows | `PlayerMRay`, from Core's state; `MRayLayer` draws it in the places of `MRayFrame` |
| A title page's trailer | `TrailerPreview`: where the trailer comes from is Core's `TrailerFinder`, through `Trailers`; when it may play is `TrailerAutoplay` |
| Lock screen and headset controls | `PlaybackCoordinator`: the session's Stop pauses |

## Rules

- A title closes by `CloseReason.User` (Close, a replacement), `CloseReason.TitleEnd`, or `CloseReason.SessionEnded`
  (the screen was destroyed or the session cleared under it: not the person's choice). `PlayerModel.close` logs
  `player close reason=…` and runs once.
- The item's end is the title's end when it is the current item, no seek is still to land, and the clock is within 2 s
  of the stream's own length: the engine's duration, when it is known and the window is complete (not growing).
  Plex's listed length is used only when the engine has none, and can run past the stream. With no length at all an
  authoritative end is enough. A short title accepts half its length at most.
- Backstop: an end far from the length that comes back at the same place (within 1 s) after a heal, and again after a
  second heal by a new session, is the stream's end. A cut that survives two fresh streams is not a hiccup, and the
  title goes on to the next episode instead of ending in Retry and Close.
- A route, quality, audio or far-seek replacement keeps position, intent and queue; events of the replaced item are
  ignored.
- A premature end, a failed item and an engine that went idle by itself resume at the checkpoint (the pending seek,
  else the last confirmed time) after 1, 2, 4 and 8 s, within the 15 s budget of `StreamReconnect` plus the load
  retries of the stream, so about 30 s. 20 s of steady play restarts the budget. Past it Retry and Close show and the
  checkpoint stays. Each attempt logs one `player heal reason=… at=…` line.
- A pause, a newer seek and Close beat a recovery. A pause set by an interruption (audio focus, headphones out) is not
  resumed over.
- Which errors heal: the link (network, timeouts, 5xx), a lost conversion (HLS 404 or 410, by a new session), the
  device's audio output failing, and a decoder failing once the server's conversion was tried. A decoder failure on
  a direct play goes to the server's conversion first. A refusal that stays (401, 403) or an unsupported file does
  not heal.
- Audio focus: Media3 requests it again on every `play()`, so a heal's `play()` takes it back.

## The paused screen

- With M-Ray on, its layer takes the place of the controls a second after a pause: names on the faces, the cast, the
  trivia, the time bar and Play, which nothing covers. Playing again removes it at once. ⋯ or a tap on the picture
  brings the usual controls back, with a lightbulb in them that returns to M-Ray, in the aspect button's place on a
  narrow screen. While the server cannot answer, the title's own cast stands there; with no cast either, the usual
  controls stay.
- The trivia is always there on a tablet and on a phone held upright. On a phone's side it opens by itself once each
  time the layer comes up, except from 1.5 times the normal text size, where it waits for its button.
- A card shows one of up to 12 facts and a tap goes to the next. A fact in view for 3 seconds without a break (most of
  the card on screen, nothing over it) counts as read: it stays until play, is gone from the next pause on, and the
  server is told. The read numbers are kept in `mray-read.json` in the app's no-backup files, which signing out leaves.
  With nothing left there is no card and no trivia button.
- It is there only for a title this screen plays: not in picture in picture, in the mini bar, on a receiver, or for a
  downloaded title. With M-Ray off the player reports nothing and nothing is asked.
- While faces are looked for, the cast stands with a note beside its heading; with nobody known yet there is only the
  note. Play stays where it is when the names arrive: `castCardShape` keeps its room from the start, and puts the
  card's heading beside the people where a small phone leaves too little height. Only a person's card moves Play aside.
- Upright, the picture moves to the top and the people are listed under it. Subtitles move above the cards, and are
  left out where they would reach Play.
- A tap on a name opens the person's card. "See all" (or "More about …" for someone the libraries have in nothing
  else) opens the performer page over the paused player. Back goes one step at a time, from the gallery to the page to
  the card, and the film stays paused; a title opened there shrinks the player to the mini bar. The page dims with the
  player and the keys for playing do nothing while it is open.
- Two minutes paused and untouched dim the whole player to a fifth (`IdleDim`), with M-Ray on or off. The touch or key
  that brings it back does nothing else.

## Trailers on title pages

- The order is Core's: the server's own trailer, Plex's online one, then YouTube through the Yattee server in the
  settings. Plex is asked as soon as the page knows its title, beside the page's own requests; nothing is asked when
  trailers are off or the device is saving power, on mobile data or reducing motion.
- `TrailerPreview` starts after the dwell once the page knows what the server keeps. A source without a picture in 8 s
  is dropped for that title for a minute and the next one is tried.
- An online address is another host's: it is opened without the server's headers or token.
- The mute button is the choice for every trailer until the app closes, and wins over the silence kept for another
  app's sound. Full screen (`TrailerScreen`) is the same player in a dialog, so it goes on from the same spot both
  ways, with sound, on black to every edge; the page's trailer counts as an open player meanwhile.
- A title to request has only online trailers, and one TMDB has no backdrop for has no place to play one.
- The page's picture fades into the page at its foot, and at its start on a wide window; the trailer fades with it.
- No watch state is written.

## Replays

`PlaybackReplayTest` replays these families as events: `ApothecaryS2E24`, `OPMS1E9`, `LastEpisode`, `CrashResume`,
`BluetoothInterruption` and `PiPFarSeek`. `RewatchResume` and `CrashResume` also run through
`PlayerDockTest` (a restored request never restarts from the beginning). `OPMS3E4` (rejected audio) is
`healPlan`'s decoder case. `PiPOrientation` is a manifest and activity matter with no decision logic.

## Known limits

- Silent audio with no engine error, and a frozen picture, are not detected: the engine reports neither.
- The activity being destroyed without a configuration change (the system reclaiming it) clears the player's model;
  `onCleared` logs `player close reason=sessionEnded source=release`. The title then comes back from the saved request.
- Picture-in-picture pauses when its window is dismissed (`ON_STOP`); it does not close the title.
