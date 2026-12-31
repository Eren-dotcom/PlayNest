# PlayNest changelog

## 2.0 — Style 14 polish (2026-12-31)

- New look: Style 14 Simple Dark Charcoal Minimal — #111111, white, mint #7EE0B8,
  mint play-tile app icon.
- Home/Library like the design: search, All/Recent/Watched/Downloads/Folders/Favorites
  chips, Continue Watching hero with mint progress, clean video rows with
  favorite + overflow (play, add to playlist, remove).
- Bottom navigation: Home, Videos (list/grid + sort + search), Playlists,
  Downloads, Settings.
- Playlists are real now: create, rename, delete, add/remove videos, Play all,
  plus a built-in Favorites playlist. Stored in Room (DB v3, migrated from v2).
- Fullscreen player like the design: center play/pause circle, title + quality
  (e.g. 1080p • 30 fps), mint seek bar, -10s/play/+10s/fullscreen/settings,
  and feature chips with Subtitles and Enhance first.
- Settings are real and saved: Appearance (Dark/Light/System), Playback
  (default speed, resume on/off), Subtitles (AI caption language + caption size),
  Downloads (Wi-Fi only, enforced for Whisper model downloads), Storage
  (sizes, clear thumbnail cache / watch history / library), Notifications
  permission, Privacy, Support with on-device last-crash report.
- Downloads screen: AI model status, library/app-data sizes, enhanced copies
  and AI caption files.
- Crash hardening so the app does not silently close on open:
  playback-service bind failures show an error instead of crashing,
  library/playlists flows are error-caught, a damaged old database falls back
  instead of crash-looping, native libs use legacy packaging extraction,
  PiP is declared in the manifest, notification/network-state permissions added,
  and any unexpected crash is saved on-device (Settings → Support).
- Version 2.0 (versionCode 2).

Existing features kept: SAF folder/file import, Media3 background playback,
queue, repeat/shuffle, speed 0.25×–4×, gestures (seek/brightness/volume),
fit/zoom resize, PiP, sleep timer, jump-to-time, screen lock, track selection,
external SRT/VTT/ASS/SSA subtitles with delay/style/cue seek, embedded tracks,
offline Whisper AI captions (import or download model), AI super-resolution
enhance to a separate MP4, GPU display look, equalizer/loudness audio.

### MX-style player tools (same 2.0)
- Smart Enhance one-tap toggle, Night Mode, Ratio dialog (Fit/Fill/Stretch/
  16:9/4:3/21:9/1:1/9:16), Shuffle, Loop, Mute, Sleep Timer dialog,
  A-B Repeat, Mirror Mode, Vertical Flip, Audio Effect, Equalizer, Speed dialog,
  Screenshot to Pictures/PlayNest, Audio Only, Rotate, Lock, Customise Items
  (choose which tools show, saved), Bookmark, Playing Queue, Favourite,
  Information, Share, Rename, Help.
- Smooth swipe-to-skip like MX: swipe shows seek preview and seeks once on
  release (no choppy jumping), sensitivity Low/Normal/High in Settings,
  optional Live swipe scrub, long-press for 2x. Skipping is swipe-only —
  no double-tap skip.
- Formats: expanded recognition (MKV/WebM/MP4/MOV/TS/HLS/DASH/FLV/AVI/WMV/
  MPEG/VOB/OGV/RM and audio MP3/AAC/FLAC/OGG/Opus/WAV/AMR/AC3/DTS/WMA/MKA…),
  HLS + DASH playback modules added, audio files can be imported and played.
  Hardware decoding with automatic software fallback; legacy containers
  (AVI/WMV/RM) still depend on device codec support.

## 2.1 — Selected missing features (4, 5, 7, 8, 9, 10, 12)
- All-codec engine: optional libVLC fallback player (VLC Engine chip / Settings)
  for AVI/WMV/RM/DTS/TrueHD and other formats Media3 cannot decode.
- Decoder switch HW / HW+ / SW (player chip + Settings > Playback).
- Auto-scan library: "Scan device for videos" reads MediaStore (internal/SD/USB).
- Pinch zoom + pan (drag while zoomed, Zoom chip resets).
- Audio delay / A-V sync slider -2000ms..+2000ms (real PCM delay processor).
- Kids Lock: blocks all touches; tap 5 times to unlock.
- Dual subtitles: second subtitle file shown at top + optional offline Hindi
  translation of the second subtitle via ML Kit (model downloads once).

### Polish pass
- Player controls auto-hide after 3.5s while playing; feedback messages fade.
- Buffering spinner in mint.
- Empty library now leads with "Scan device for videos".
- Format badge (MKV/MP4/…) and Watched badge on video rows.
- Splash screen: charcoal with app icon.
- Cross-checked Media3 1.4.1 and libVLC 3.7.8 APIs against the real AARs;
  audio output forced to PCM so the audio-delay processor always applies.
