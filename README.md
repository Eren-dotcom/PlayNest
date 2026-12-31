# PlayNest

**Version 2.2 — Style 14 Simple Dark Charcoal Minimal (#111111, white, mint #7EE0B8).** See [CHANGELOG.md](CHANGELOG.md).

PlayNest is a local-first Android video player project. It is designed around user-selected device files, a Media3 playback service, and an offline Room library. Optional model downloads use the internet (Whisper captions, and Google ML Kit Hindi translation when enabled); playback and caption generation do not.

## Scope

The source implementation includes:

- Storage Access Framework folder and single-file import without copying or modifying source videos.
- A local library with search, favorites, resume positions, generated thumbnails, and a playback queue.
- Home/Videos/Playlists/Downloads/Settings tabs, real user playlists (create/rename/delete/add/remove/Play all), list/grid videos with sorting, and saved settings (appearance, default speed, resume, subtitle language/size, Wi-Fi-only model downloads, storage cleanup).
- Service-owned ExoPlayer playback with hardware decode and software fallback.
- Play/pause, seeking, next/previous, repeat/shuffle, playback speed (0.25×–4×), track selection, PiP, and a service-side sleep timer.
- Tap/double-tap, horizontal seek, left-side brightness and right-side volume gestures, fit/fill/fixed-size display modes, and jump-to-time controls.
- Local SRT, VTT, ASS, and SSA subtitle parsing, an in-player external-file picker, sidecar matching, cue seeking, delay, and display styling. External files are read locally and are not uploaded.
- Playback-time platform audio effects and bounded Media3 GPU video effects with device fallbacks.
- Offline AI integration: import a local Whisper folder or download an official Whisper model in the app to generate local SRT captions. INT8 is the default, with optional FP32 for verified smaller models, explicit language handling, and overlapping caption windows with duplicate-cue cleanup. An imported ONNX super-resolution model can create a separate enhanced MP4 without modifying the source. These paths require the build-time native dependencies and device testing described below.

The local format catalog recognizes common MP4/M4V, WebM, Matroska, 3GP/3G2, MOV, TS/M2TS/TP/TRP, FLV/F4V, MPEG/M2V/VOB, AVI/WMV/ASF, OGV/OGM, RM/RMVB, and WTV/DVR-MS/MXF filenames. **Recognition is not a playback guarantee:** Media3 must have a container demuxer and the device must support the sample codecs. Legacy containers such as AVI/WMV may therefore report an unsupported-format/codec error; PlayNest does not silently transcode them or claim universal playback.

PlayNest does **not** provide streaming, URL playback, video or subtitle downloads, cloud sync, online subtitle search, sharing, trimming, clip creation, general export, or playback denoising. No AI model is bundled; users can import a local model folder or choose an official in-app Whisper download. At runtime, network use is only those optional model downloads (Whisper, plus Google ML Kit translation model when dual-subtitle translation is enabled; ML Kit includes Google data-transport diagnostics). Both respect the Wi-Fi-only setting.

## Build

Open the project in Android Studio with JDK 17 and Android SDK 34, or run with a locally installed Gradle 8.7:

```text
gradle testDebugUnitTest assembleDebug
```

Note: the Gradle wrapper JAR is not committed in this repository, so `./gradlew` will not work from a fresh checkout — install Gradle 8.7 (or generate the wrapper once with `gradle wrapper --gradle-version 8.7`). CI installs Gradle 8.7 itself. The Android SDK and Maven dependencies must be available in the build environment. The build also fetches the pinned Sherpa ONNX AAR when it is absent; for an offline build, place the exact artifact described in `app/libs/README.md` there first.

APK builds are intended to run in **GitHub Actions** using [`.github/workflows/build-debug-apk.yml`](.github/workflows/build-debug-apk.yml). After the project is committed and pushed, run **Actions → Build debug APK → Run workflow**, or push to trigger the workflow. It installs JDK 17 and Android SDK 34, runs `:app:assembleDebug`, and uploads the debug APK as the `playnest-debug-apk` artifact. This is a debug build, not a signed release build.

## All-codec engine (libVLC) trajectory

The optional VLC engine uses `org.videolan.android:libvlc-all:3.6.5` (VLC core 3.0.22-rc1), the last line compatible with compileSdk 34 / AGP 8.5.2. libVLC 3.7.8 (VLC 3.0.25) requires compileSdk 36, which needs an AGP upgrade (≥8.6, realistically newer) plus a CI SDK platform change; that upgrade is deferred and tracked as planned work, not a one-line bump. Until then the VLC engine is opt-in (default off), shows embedded subtitles only, and dual subtitles remain a Media3-player feature.

## Validation status

The GitHub Actions build compiles the app and runs the unit tests; on-device playback, codec, and AI tests remain pending. This is not a verified APK release. A local Kotlin 1.9.24 JVM harness has passed 47 tests (11 subtitle-parser, 3 bounded-reader, 2 video-settings, 6 caption-timing, 3 caption-language, 4 PCM/resampler, 2 format-catalog, 6 gesture-math, 4 jump-time-parser, and 6 Whisper-model-catalog tests) using lightweight JUnit stubs. The gesture and jump-time suites include deterministic generated-input invariant checks inspired by the [property-based-testing skill](https://github.com/sickn33/agentic-awesome-skills/blob/main/skills/property-based-testing/SKILL.md): valid values are generated directly, seeds are pinned, volume/brightness results stay in bounds, and valid clock values round-trip to milliseconds. A temporary converter harness also passed byte-buffer and flexible-Image stride, crop, origin, encoding, and bounds checks. Additional deterministic checks passed 500 independent PCM-reference cases, 5,000 extreme caption cases, and 1,600 mixed resampler/caption/timestamp cases. Earlier temporary Kotlin stub checks covered the player, service, library, and activity sources; the latest Android-only edits still require Gradle compilation. The new in-app model downloader and its Android UI integration still require Gradle compilation and device network/storage testing. These checks are not a substitute for Gradle, Android instrumentation, native-runtime, SAF-permission, codec, queue, gesture, or device-effect testing. An [Android UI journey specification](docs/journeys/README.md) is included for the local import/playback flow, but it is **NOT RUN** without a device. The Gradle wrapper attempt in this environment was blocked while downloading Gradle 8.7 by a TLS handshake failure. The pinned Sherpa AAR URL and SHA-256 were confirmed in GitHub release metadata, but downloading the asset was blocked by the sandbox TLS connection. 

See the [product and architecture plan](docs/PLAYNEST_VIDEO_PLAYER_PLAN.md) for the broader roadmap and device-testing guardrails.
