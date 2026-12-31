# PlayNest Android UI journeys

## Skill applied

This directory applies the [Android UI Journey Testing skill](https://github.com/sickn33/agentic-awesome-skills/blob/main/skills/android-ui-journey-testing/SKILL.md): ordered XML actions, explicit state assertions, fail-fast execution, bounded state checks, and safe JSON outcome reporting.

**Current status: NOT RUN.** This checkout has no Android device/ADB validation available. A journey specification is not evidence that the UI passed.

## Journey

- [`local-library-and-playback.xml`](local-library-and-playback.xml) covers launching the library, importing a prepared local MP4 through the system document picker, opening it, pausing and resuming playback, and returning to the library.
- The fixture must be a device-supported MP4 of at least 60 seconds. Use operator-supplied, non-personal test media and an authorized device serial.

## Execution contract

1. Confirm the device serial, `com.playnest.player` package, and permitted test environment. Use `adb -s <serial>` when more than one device is connected.
2. Parse the journey XML with external entities disabled. Execute actions in order and stop at the first failure; mark subsequent actions `SKIPPED` and record the observed reason.
3. Use bounded polling for imports, playback, and screen transitions. Inspect the accessibility hierarchy with `uiautomator dump` and screenshots where needed; do not treat a fixed sleep as proof that a screen is ready.
4. If coordinate-based taps are necessary, calculate the center of the observed bounds. Compose video surfaces may not be exposed to standard accessibility trees, so prefer visible labels/semantics and do not invent coordinates.
5. Write a JSON outcome with top-level `journey` and `results` fields. Each result should contain `action`, `status` (`PASSED`, `FAILED`, or `SKIPPED`), `commands`, and `comment`.
6. Keep raw commands only when they are non-sensitive. Redact personal data, credentials, tokens, and sensitive screenshots or UI dumps before sharing reports.

No JSON result is included here because the journey has not been executed.
