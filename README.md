# Karaoke for AGAMA

Full-screen, synced lyrics over the AGAMA Car Launcher on an Android head unit.

- Follows whatever is playing (Spotify etc.) through Android media sessions
- Synced lyrics from [LRCLIB](https://lrclib.net), cached on the device for offline replay
- Optional: hide while moving (GPS speed gate, off by default) and auto-show when stopped

## Install

Open this on the head unit's browser and install:

**https://github.com/DavidMuhicFRI/agama-karaoke/releases/latest/download/karaoke.apk**

Then open **Karaoke Setup**, grant the permissions, and add **Karaoke** as a shortcut in AGAMA.

### No hotspot: Karaoke Link (phone app)

Install on the phone: **https://github.com/DavidMuhicFRI/agama-karaoke/releases/latest/download/karaoke-link.apk**

Open it, allow Bluetooth, and leave the link on. On the head unit: Karaoke Setup → Phone link → Choose phone.
Whenever the head unit has no internet, lyric and translation requests go to the phone over Bluetooth
(RFCOMM) and the phone fetches them with mobile data. Only lyric/translation hosts are allowed.

Every push to `main` builds a new signed APK via GitHub Actions; installing it updates the app in place.

## How it works

| Part | File |
| --- | --- |
| Playing song and position | `media/MediaTracker.kt` |
| Lyrics lookup and cache | `lyrics/LyricsRepository.kt`, `lyrics/LrcParser.kt` |
| Overlay drawing | `overlay/LyricsView.kt`, `overlay/OverlayController.kt` |
| Speed gate | `SpeedMonitor.kt` |
| Glue | `KaraokeService.kt` |
