# PlayNest Local Video Player
## Local-first product, architecture, and feature plan

**Date:** 30 December 2026
**Repository:** PlayNest
**Status:** Implementation in progress; Android build and device validation pending

---

## 1. Scope and product vision

Build an original, offline-first **local Android video player** inspired by MX Player's familiar viewing experience:

- play videos stored on the device;
- manage a local library, playlists, favorites, and resume positions;
- use hardware-accelerated playback with graceful fallback;
- load embedded or external subtitles and generate offline live captions;
- enhance video during playback; and
- clear or improve audio during playback.

**PlayNest is only a local video player.** It does not stream videos, open URLs, download media, use local-network sharing, sync to a cloud, provide online subtitle search, or include a video editor/export studio.

After the app and any AI models are installed, all core features work without internet. Users can import models from local files or optionally download pinned official Whisper archives in the app. Videos and subtitle files are never downloaded; a strict local-only variant would omit the internet permission and use manual imports only.

### Working assumptions

1. **Live subtitles** means captions generated from the audio of a local video while it plays. It does not mean live-TV or microphone input.
2. **Offline subtitles** means loading, synchronizing, styling, and using local subtitle files, plus optional local SRT/VTT output from generated captions.
3. **Video enhancement** means player-side effects and optional upscaling. The original video is never modified.
4. **Clear audio** means playback-time equalization, loudness control, and optional noise/voice enhancement. It does not mean audio editing or export.
5. The initial target is Android 8.0+ (API 26), with device capability checks for advanced features.

---

## 2. MX Player reference and alignment

MX Player's official Android listing and feature page were reviewed. PlayNest will match its observable viewing behavior and feature structure, not its proprietary source code, decoders, branding, or assets.

| Area | MX Player advertises | PlayNest local-only response |
|---|---|---|
| Playback | Hardware acceleration and broader decoding options | Use Media3/ExoPlayer and device codecs first, with software fallback and an optional license-reviewed native fallback. |
| Formats | MP4, MKV, AVI, FLV, MOV, WebM, and more | Recognize a broad set of local filename extensions, but rely on Media3 demuxing and device codecs; unsupported legacy containers report an error rather than being silently transcoded. |
| Subtitles | Embedded/external subtitles, SRT, VTT, ASS/SSA and others, gestures, online services | Provide local embedded/external subtitles, sidecar matching, sync, styling, and offline caption generation. Online services are out of scope. |
| Controls | Swipe, tap, pinch, zoom, and pan | Implement tap/double-tap, horizontal seek, left brightness, right volume, fit/fill/fixed-size modes, queue navigation, repeat/shuffle, and jump-to-time. Pinch/pan and seek thumbnails remain roadmap items. |
| Multitasking | Picture-in-picture and background playback | Use Android PiP and a Media3 media session for local playback. |
| Library | Local media, resume information, and streaming features | Provide local folders, search, playlists, favorites, thumbnails, and resume positions only. Streaming is excluded. |
| Enhancement | The official page does not clearly present a general AI upscaler | Make offline player-side enhancement and clear audio a PlayNest differentiator, with realistic device limits. |

VLC Android was also reviewed for left/right brightness-volume gestures, horizontal seek, track/delay controls, aspect/orientation options, lock, sleep timer, 0.25×–4× speed, jump-to-time, equalizer, PiP, and repeat modes. The polish pass implements the applicable local controls listed above; audio delay, A-B repeat, and seek previews remain separate roadmap items.

Sources: [VLC Android video player](https://docs.videolan.me/vlc-user/android/3.X/en/video/video_player.html), [VLC Android features](https://www.videolan.org/vlc/download-android.html), [MX Player official video-player page](https://www.mxplayer.in/video-player), and [Google Play listing](https://play.google.com/store/apps/details?id=com.mxtech.videoplayer.ad).

**Important:** do not promise that every video will play or that AI will recover genuine detail that was never captured. AI upscaling can improve perceived sharpness, but codec support and model performance vary by device.

### Player polish pass — 30 December 2026

Implemented in source: single-file SAF import, best-effort persistent import of local `ACTION_VIEW` videos with playback fallback when metadata import fails, a library playback queue with next/previous and resume positions, repeat-off/all/one and shuffle controls, 0.25×–4× speed cycling, left brightness/right volume gestures, double-tap play/pause, four display sizing modes, strict jump-to-time parsing, and codec/container-aware error guidance. The format catalog is an opening/discovery aid, not a promise of decoder support. Native FFmpeg fallback remains excluded until licensing, architecture, and device testing are reviewed.

Still not claimed: universal “all forms” playback, pinch/pan, seek thumbnails, A-B repeat, audio-delay rendering, deinterlacing, or universal legacy-container support. These need separate implementation and real-device validation.

---

## 3. Research findings and technical choices

| Feature | Research finding | PlayNest implementation choice |
|---|---|---|
| Local playback | Media3 supports progressive local media, track selection, subtitles, and media sessions; actual sample-codec support depends on the device. | Use Media3 ExoPlayer with local `content://` URIs from the Storage Access Framework and hardware decoding first. |
| File access | Android SAF lets users grant access to selected files or folders without broad storage access. | Use SAF/content URIs, persistable permissions where supported, and clear missing-file/revoked-permission states. |
| Offline subtitles | Media3 supports several standalone subtitle formats, including SRT, WebVTT, TTML, and SSA/ASS. | Start with SRT, VTT, ASS, and SSA; add a local parser/manager for sidecar matching, sync, style, and generated-caption output. |
| Offline live captions | sherpa-onnx and whisper.cpp provide on-device speech recognition options; mobile models need careful size, latency, and memory benchmarking. | Use a quantized local ASR model behind an `OfflineSpeechRecognizer` interface, with VAD and bounded PCM chunks. No microphone permission is needed because the app processes existing video audio. |
| Video upscaling | ONNX Runtime provides Android mobile inference and a super-resolution example; its example is image-based, so video needs a separate frame pipeline and performance validation. | Use GPU effects for normal playback and optional ONNX-based upscaling only after real-device benchmarks. Never make AI a requirement for smooth playback. |
| Basic clear audio | Android provides `Equalizer` and `LoudnessEnhancer` effects that can attach to a player audio session. | Use these for equalizer presets, loudness control, and safe gain where supported by the device. |
| Playback noise suppression | Android `NoiseSuppressor` is documented for captured signals/`AudioRecord`, not for cleaning a video's playback audio. | Do not use it as the playback solution. Evaluate a custom local audio pipeline or on-device denoise model separately, with latency and fallback handling. |
| Advanced audio cleanup | FFmpeg provides local audio filters such as denoising and loudness normalization, but native inclusion requires license/patent review. | Keep FFmpeg optional. Prefer platform effects first; evaluate a native audio renderer only if testing proves it is necessary. |

### Research sources

- [Android Media3 supported formats](https://developer.android.com/media/media3/exoplayer/supported-formats)
- [Android Media3 media items and subtitle sideloading](https://developer.android.com/media/media3/exoplayer/media-items)
- [Android SAF document access](https://developer.android.com/training/data-storage/shared/documents-files)
- [Android Equalizer](https://developer.android.com/reference/android/media/audiofx/Equalizer)
- [Android LoudnessEnhancer](https://developer.android.com/reference/android/media/audiofx/LoudnessEnhancer)
- [Android NoiseSuppressor — capture-path limitation](https://developer.android.com/reference/android/media/audiofx/NoiseSuppressor)
- [ONNX Runtime mobile deployment](https://onnxruntime.ai/docs/tutorials/mobile/)
- [ONNX Runtime mobile super-resolution example](https://onnxruntime.ai/docs/tutorials/mobile/superres.html)
- [sherpa-onnx offline speech recognition and Android](https://k2-fsa.github.io/sherpa/onnx/android/index.html)
- [whisper.cpp Android example](https://github.com/ggml-org/whisper.cpp/blob/master/examples/whisper.android/README.md)
- [FFmpeg audio filters](https://ffmpeg.org/ffmpeg-filters.html) and [FFmpeg legal considerations](https://www.ffmpeg.org/legal.html)

---

## 4. Local-only architecture

```text
+---------------------------------------------------------------+
| Compose UI                                                     |
| Library | Player | Subtitles | Enhance | Clear Audio | Settings  |
+---------------------------+-----------------------------------+
                            |
+---------------------------v-----------------------------------+
| PlaybackService / MediaSession                                |
| ExoPlayer + PlayerController + TrackSelection + LoadControl   |
+---------------------------+-----------------------------------+
                            |
          +-----------------+------------------+
          |                                    |
+---------v----------+               +---------v-----------+
| Local media library|               | Offline subtitle    |
| SAF + Room + search|               | engine              |
| metadata/thumbnails|               | parsers + sidecars  |
+--------------------+               | + local ASR captions|
                                     +---------------------+

+---------------------------------------------------------------+
| Local processing engines                                      |
| Video: GPU effects / optional AI upscaling preview            |
| Audio: Equalizer + LoudnessEnhancer / optional local denoise  |
+---------------------------------------------------------------+
                            |
+---------------------------v-----------------------------------+
| Core services: DataStore | WorkManager | ModelManager | AI    |
+---------------------------------------------------------------+
```

### Suggested Gradle modules

- `app`: entry point, navigation, themes, and dependency wiring.
- `feature-library`: local folder import, search, playlists, resume, and metadata.
- `feature-player`: local player, gestures, track selection, PiP, and playback settings.
- `feature-subtitles`: local parsers, sidecar matching, subtitle controls, and offline ASR captions.
- `feature-enhance`: playback-time video effects and optional AI preview.
- `feature-audio`: clear-audio controls, platform effects, and optional local denoise pipeline.
- `core-media`: local content URIs, codec adapters, and playback abstractions.
- `core-ai`: local model validation, inference sessions, and capability checks.
- `core-data`: Room entities/DAOs, DataStore, and background-job contracts.

### Main local data flows

**Local video playback**

```text
user-selected content URI
  -> MediaItem
  -> ExoPlayer
  -> hardware decoder with software fallback
  -> PlayerView + optional caption overlay
```

**Offline subtitles and live captions**

```text
embedded track or local subtitle file
  -> parser / sidecar matcher
  -> synchronized subtitle overlay

local video audio
  -> PCM extraction / VAD / bounded chunks
  -> quantized on-device ASR model
  -> timestamped captions + optional SRT/VTT output
```

**Offline clear audio**

```text
selected local audio track
  -> platform Equalizer / LoudnessEnhancer / safe gain
  -> optional capability-gated local denoise or voice cleanup
  -> audio output
```

**Offline video enhancement**

```text
local video
  -> hardware decode / render
  -> GPU filters OR optional AI upscaler
  -> screen
```

No network data source is part of the architecture. Enhancement and audio processing must never block normal local playback; unsupported or slow models fall back to the original audio/video path.

---

## 5. Feature plan

### Phase A — Local player MVP

- Import user-selected local videos and folders through SAF.
- Local library, search, playlists, favorites, thumbnails, and resume positions.
- Play/pause, seek, previous/next, playback speed, volume, and audio focus.
- Hardware decode with automatic software fallback on decoder failure.
- Audio, video, and embedded subtitle track selection.
- Aspect ratio, rotation, zoom/pan, brightness, and familiar gestures.
- Picture-in-picture and background playback through a media session.
- Screen lock, sleep timer, and controllable UI auto-hide.
- No streaming, URL playback, media downloads, or network sharing.

### Phase B — Offline subtitles

- Embedded text tracks plus local SRT and WebVTT initially.
- ASS/SSA support with a clear fallback for advanced styling.
- Automatically match sidecar files by video basename and folder.
- Select language/track, disable subtitles, and adjust delay.
- Font, size, color, background, shadow, position, and safe-area settings.
- Previous/next cue, cue list, search, and subtitle gestures.
- Simple in-player timing correction; no standalone subtitle editor.
- Optionally save generated captions as local SRT/VTT files.
- Offline live captions using a quantized local ASR model, VAD, and bounded audio chunks.
- Optional in-app downloads of pinned official Whisper models, with size/hash verification and manual local import as a fallback. INT8 remains the default; FP32 is offered only for Tiny/Base/Small archives whose extracted files fit the 2 GiB model-store cap, with storage and memory warnings. Medium remains INT8-only.
- Handle pause, seek, track changes, model reloads, and missing models gracefully.
- No online subtitle search or cloud translation.

### Phase C — Offline clear audio

- Select the desired local audio track and language.
- Equalizer presets and custom band adjustment where supported.
- Loudness enhancement with safe gain/limiting to reduce clipping.
- Basic bass/voice presets and audio normalization where available.
- Optional local denoise or voice-cleanup pipeline for supported devices.
- Show whether each effect is supported and provide an original-audio fallback.
- Do not use Android `NoiseSuppressor` for playback; it is designed for captured audio.
- Do not export or modify the original audio/video file.

### Phase D — Offline video enhancement

**Fast playback mode**

- Brightness, contrast, saturation, gamma, and color temperature.
- Light sharpening and denoising shaders.
- Deinterlacing where supported.
- Aspect ratio, crop, rotation, zoom/pan, and HDR tone mapping where supported.

**Optional AI upscaling mode**

- Short before/after preview before enabling the feature.
- Profiles such as general, anime, and low-light footage.
- Quality/performance modes and a visible processing-status indicator.
- Automatic fallback to GPU effects or original playback when the model is unsupported or too slow.
- Original video remains unchanged; this is a viewing feature, not an editing/export product.

### Phase E — Advanced local-only features

- Content-hash subtitle matching for renamed videos.
- Offline speech alignment for automatic subtitle timing correction.
- Dual subtitles and optional on-device translation.
- Speaker diarization where a suitable local model and device resources allow it.
- Automatic chapters, scene detection, and seek-thumbnail previews.
- Duplicate-video detection and smart local playlists.
- Encrypted private library using Android Keystore-backed keys.
- On-device playback diagnostics and saved quality profiles.
- Android TV and large-screen local playback.

---

## 6. Smooth local playback and offline requirements

1. **Hardware first, fallback second:** use Media3/device decoders and only fall back to software when necessary.
2. **Keep heavy work off the UI thread:** metadata scanning, thumbnails, ASR, and enhancement run in bounded background work.
3. **Use bounded local buffering:** tune buffering for local files without unbounded memory use; network streaming buffer tuning is out of scope.
4. **Cache useful metadata locally:** resume positions, track preferences, thumbnails, subtitle settings, and model status belong in Room/DataStore.
5. **Test real codecs:** include H.264, HEVC, AV1 where supported, high-bitrate 1080p/4K, interlaced content, and files with multiple tracks.
6. **Preserve audio/video sync:** test pause, seek, speed changes, subtitle overlay, and optional audio/video processing together.
7. **Measure, don't assume:** record startup time, seek latency, buffering events, dropped frames, CPU/GPU use, battery drain, and thermal throttling on a device matrix.
8. **Fail gracefully:** unsupported codecs, missing models, or slow AI should produce a useful message and a working original playback path.

Suggested initial quality targets, validated on actual devices:

- cold local playback start within roughly 2 seconds for a typical mid-range-device file;
- responsive seeking for indexed local files;
- no visible UI jank while controls, subtitles, or metadata update;
- live captions within a defined latency budget on supported devices; and
- enhancement/clear-audio mode never reduces normal playback performance when disabled or unavailable.

These are engineering targets, not claims about every Android device.

---

## 7. UI and user experience

### Screens

1. **Library:** Continue Watching, All Videos, Playlists, Favorites, and local folder access.
2. **Player:** full-screen local video, auto-hiding controls, timeline, track selector, subtitles, enhancement, clear audio, and PiP.
3. **Subtitles:** local track selection, delay, style, cue list, offline ASR status, and optional SRT/VTT output.
4. **Enhance:** profile selection, before/after preview, quality/performance mode, and processing status.
5. **Clear Audio:** audio track, equalizer, loudness, voice preset, denoise availability, and original-audio reset.
6. **Settings:** decoder fallback, gestures, local buffering, model management, privacy, and licences.

### Visual direction: “Quiet Cinema”

- Near-black canvas `#0C0D0F`, dark surfaces `#17191C`, warm white text `#F2F0EA`.
- One restrained projector-amber accent `#E8A33D` for progress and active states.
- Roboto/Roboto Flex typography and a simple lowercase `playnest` wordmark.
- Video dominates the player; controls appear on tap and auto-hide.
- Subtitle and enhancement controls use compact bottom sheets.
- Use real thumbnails and negative space; avoid purple gradients, glassmorphism, neon glow, sparkles, robots, fake AI badges, and generic dashboard cards.
- The polished local-only visual reference is `design/playnest-local-offline.png`.

---

## 8. Delivery roadmap

Timings are indicative for a small team and must be adjusted after prototypes and device testing.

| Phase | Indicative duration | Deliverable | Exit criterion |
|---|---:|---|---|
| 0. Validation | 1–2 weeks | Device matrix, Media3 local playback prototype, subtitle parser spike, offline AI/audio feasibility spike | Local playback and one subtitle format work on representative devices. |
| 1. Local MVP | 4–6 weeks | Library, playback, tracks, gestures, resume, PiP/background playback | Stable local player with graceful codec and permission fallback. |
| 2. Offline subtitles | 2–3 weeks | SRT/VTT/ASS/SSA, sidecar matching, sync/style, live-caption foundation | Offline subtitle workflow works end to end inside the player. |
| 3. Audio and enhancement | 3–5 weeks | Clear-audio controls, GPU filters, enhancement profiles, before/after preview | Effects are smooth and original playback remains available. |
| 4. Offline AI | 5–8 weeks | Quantized ASR captions and optional upscaling/denoise models with benchmarks | Offline features work without internet and have safe fallbacks. |
| 5. Polish and expansion | Ongoing | Chapters, privacy, TV, accessibility, advanced local organization | Release candidate passes local-only, device, permission, and regression tests. |

### Recommended first release

Ship a focused local-player MVP:

- local library + smooth hardware playback;
- audio/video/subtitle track selection;
- gestures + resume + PiP/background playback;
- SRT/VTT subtitles with sync/style; and
- lightweight video and audio enhancements.

Keep live ASR, AI upscaling, and advanced denoise optional until their quality, size, latency, and power use are proven.

---

## 9. Ultra-advanced local-only suggestions

| Priority | Idea | Why it is useful | Main challenge |
|---|---|---|---|
| 1 | Content-hash subtitle matching | Finds the right subtitle even when a video is renamed | Hashing large files can be expensive; use background indexing. |
| 2 | Offline speech alignment | Corrects subtitle timing using local speech recognition | ASR errors and accents can produce inaccurate timestamps. |
| 3 | Scene-aware enhancement profiles | Anime, low-light, old footage, and sports can use different processing | Avoid over-processing and benchmark each profile. |
| 4 | Player-side voice cleanup | Reduces background noise and improves speech clarity | Aggressive denoise can sound unnatural; needs listening tests. |
| 5 | Dual subtitles and offline translation | Useful for learning and multilingual viewing | Layout, translation quality, and timing complexity. |
| 6 | Speaker diarization | Labels different speakers in generated captions | Requires a suitable local model and sufficient memory. |
| 7 | Automatic chapters and thumbnails | Makes long local videos easier to navigate | Scene detection must be conservative. |
| 8 | Duplicate detection and smart playlists | Helps organize a large local library | Metadata and storage scans must remain background tasks. |
| 9 | On-device playback diagnostics | Helps users understand stutter and audio/video sync issues | Must be opt-in and privacy-conscious. |
| 10 | Encrypted private library | Protects personal local media without a cloud service | Keystore, backup, and revocation behavior need careful testing. |

---

## 10. Testing, privacy, and licensing guardrails

### Local-only and device tests

- Test with airplane mode enabled from the first launch through playback, subtitles, enhancement, and clear audio.
- Test low-, mid-, and high-end phones and tablets with local MP4/MKV/WebM samples, multiple tracks, high-bitrate video, and corrupt files.
- Test denied/revoked SAF permission, moved or deleted files, missing subtitle files, low storage, and low memory.
- Test subtitle timing across pause, seek, playback-speed changes, and SRT/VTT round trips.
- Execute the [Android UI journey specification](journeys/README.md) on an authorized device with bounded polling, fail-fast assertions, and redacted JSON reports. The import/playback journey is currently **NOT RUN**.
- Use deterministic property-based checks for pure gesture and time-parser logic: generate valid domain values directly with pinned seeds, assert independent invariants (stream bounds and millisecond round trips), and preserve any failure as a named regression example. This complements, rather than replaces, device tests.
- Test audio effects for latency, clipping, and original-audio reset.
- Test AI model absence, unsupported delegates, thermal throttling, cancellation, and fallback.

### Privacy and permissions

- Local playback and all offline features must work without internet after installation.
- The current app requests `INTERNET` only for optional official Whisper model downloads. Manual model import remains available; a strict local-only build should omit `INTERNET` and use local imports only.
- Processing existing video audio for captions does not require microphone permission.
- Request only permissions needed for local file access and playback; do not request broad storage access by default.
- Do not include third-party advertising or tracking in the core player.
- Provide clear data deletion and local model/cache management.

### Licensing and content boundaries

- Review FFmpeg LGPL/GPL obligations and codec patent implications before shipping a native fallback.
- Review every AI model's license before bundling or redistributing weights.
- Support user-owned or otherwise permitted media; do not build DRM circumvention or unauthorized content extraction features.
- Keep third-party notices and open-source licenses in the app.

---

## 11. Next implementation step

The native Kotlin/Compose project and the first local-player source paths are now present. The next required step is to run the Gradle unit tests and `assembleDebug` in an Android SDK 34/JDK 17 environment, then validate the implementation on real devices.

After that build, validate:

1. which codecs and local containers the target devices actually support;
2. SRT/VTT/ASS playback and sidecar matching;
3. offline ASR model size, memory, and caption latency;
4. which Android audio effects work with the player audio session; and
5. whether AI enhancement/denoise is practical during playback or should remain a later optional feature.

---

## Sources

- MX Player official video-player page: https://www.mxplayer.in/video-player
- MX Player Google Play listing: https://play.google.com/store/apps/details?id=com.mxtech.videoplayer.ad
- Android Media3 supported formats: https://developer.android.com/media/media3/exoplayer/supported-formats
- Android Media3 media items and subtitle sideloading: https://developer.android.com/media/media3/exoplayer/media-items
- Android Media3 track selection: https://developer.android.com/media/media3/exoplayer/track-selection
- Android Media3 background playback: https://developer.android.com/media/media3/session/background-playback
- Android SAF document access: https://developer.android.com/training/data-storage/shared/documents-files
- Android Equalizer: https://developer.android.com/reference/android/media/audiofx/Equalizer
- Android LoudnessEnhancer: https://developer.android.com/reference/android/media/audiofx/LoudnessEnhancer
- Android NoiseSuppressor: https://developer.android.com/reference/android/media/audiofx/NoiseSuppressor
- ONNX Runtime mobile deployment: https://onnxruntime.ai/docs/tutorials/mobile/
- ONNX Runtime mobile super-resolution: https://onnxruntime.ai/docs/tutorials/mobile/superres.html
- sherpa-onnx Android/offline speech recognition: https://k2-fsa.github.io/sherpa/onnx/android/index.html
- whisper.cpp Android example: https://github.com/ggml-org/whisper.cpp/blob/master/examples/whisper.android/README.md
- FFmpeg audio filters: https://ffmpeg.org/ffmpeg-filters.html
- FFmpeg legal considerations: https://www.ffmpeg.org/legal.html
