# Offline AI build prerequisite

`app/build.gradle.kts` fetches the official Sherpa ONNX 2.0.4 Android AAR into this directory before Android compilation when it is absent. This is a build-time dependency. PlayNest requests `INTERNET` only for optional model downloads (Whisper, and Google ML Kit translation when enabled); it does not download videos or subtitle files at runtime. If this AAR is present with the pinned hash, the build never re-fetches it, so a cached copy makes the build offline-safe.

- Artifact: `sherpa-onnx-2.0.4.aar`
- Source: https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.4/sherpa-onnx-2.0.4.aar
- SHA-256: `1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc`

For an entirely offline build, place that exact AAR in this directory manually and ensure the Maven dependencies, including Commons Compress, are already cached. Do not substitute a different version without reviewing the JNI and native ONNX Runtime APIs. The APK packaging rule selects one `libonnxruntime.so`; native ABI and codec behavior still require an on-device build test.

The transcode path accepts explicit YUV420 planar/semi-planar byte buffers and flexible `YUV_420_888` images. Flexible decoding reads crop-aware plane row/pixel strides; flexible encoding uses a packed I420 intermediate before writing the codec-provided planes. Unsupported formats and unaligned encoder crop origins fail explicitly. Codec accessor ownership, EOS, and muxing still require on-device validation.

Models are not bundled in this repository. Users can import a model folder through SAF or choose a pinned official Whisper archive in the app. Downloads are size- and SHA-256-checked. INT8 remains the default; FP32 is optional for Tiny, Base, and Small archives when the extracted model fits the 2 GiB store limit, while Medium remains INT8-only. Only the required encoder, decoder, and token files for the selected precision are extracted; English-only downloads also receive a small `language.txt` metadata file. After installation, caption generation is offline.
