# DOT — The Assistant

An Android voice & screen assistant powered by the **Gemini Live API** (`gemini-4-live`) — free for anyone with a Google AI Studio API key (no ChatGPT Pro subscription required).

**[Download Latest Release (v1.5.0)](https://github.com/1227akash/Dot-The-Assistant/releases/latest)** — standalone Android APK for 32-bit and 64-bit ARM phones running **Android 13 or later** (no PC or backend server needed).

## Features

- **In-app animated auto-updater** — checks GitHub Releases automatically on every app open (`onResume`, throttled 10 min), displays a sleek animated popup with short highlights + prominent **Update now** / **Remind me later** / **Cancel** buttons, verifies SHA-256, and opens the Android installer automatically.
- **True Light & Dark mode + polished layout** — transparent anti-aliased OpenGL Start button (zero border in Light mode), visible top header (`DOT` pill + adaptive `•••` menu), crisp version badge (`DOT vX.Y.Z`), and `Dark` | `Light` | `System` switcher.
- **Live message typing in your exact language** — types messages word-by-word live inside WhatsApp/Messages/Instagram in the exact language & script you speak (English → English, Hindi/Hinglish → Roman Hinglish by default).
- **Faster response & sharper hearing** — 30 ms mic chunks, `START_SENSITIVITY_HIGH` + `END_SENSITIVITY_HIGH` (`silenceDurationMs: 320`, `prefixPaddingMs: 120`), `inputAudioTranscription`, `thinkingLevel: MINIMAL`, jitter-buffered 24 kHz audio output, hardware echo cancellation/noise suppression, and automatic `AudioFocus` ducking for Reels/videos.
- **Full Camera & Gallery control** — `camera_action` (`open_camera`, `open_video_camera`, `take_photo`, `flip_camera`, `photo_mode`, `video_mode`, `start_recording`, `stop_recording`) and `gallery_action` (`open`, `share`, `delete`, `favorite`, `info`, `edit`) plus `open_latest_photo`.
- **Exact screen tapping & chat opening** — **`tap_text(text)`** and **`get_screen_elements()`** Accessibility node tools tap the exact center of any chat row, contact, or button (never the chat above/below!).
- **Call contacts by name** — **`call_contact(name)`** tool with fuzzy name matching (enable once in **Settings → Contacts & calling**; falls back to dialer if direct-call permission isn't granted).
- **Direct app finder, smooth scroll & single-press Back** — `open_app` / `list_apps` fuzzy app launcher, longer smooth `380 ms` swipes (`52%` height) + `notifications` action, and `1.2 s` cooldown so saying "back" once presses Back **exactly once**.
- **Settings** — open **••• → Settings** to:
  - Toggle **Assistant voice ON/OFF**.
  - Toggle **Captions ON/OFF** when assistant voice is off.
  - Grant **Contacts & calling** permission for calling by name.
  - Grant **Photos & gallery** permission for opening latest photos, screenshots & videos.
  - Switch **DOT logo color** across 6 adaptive launcher icons (`Blue`, `Emerald`, `Violet`, `Coral`, `Amber`, `Rose`) in a clean 2×3 grid.
  - Change or remove your encrypted **Gemini API key**.
- **Same sleek UI & controls layout** — interactive foil-pouch intro, setup guide, Home circle button, Quick Settings tile, Home Screen widget, floating cursor, highlights, and Accessibility safety guards.

## Security

- Release APK is **R8 minified, resource-shrunk, non-debuggable, and v2-signed**.
- API keys are stored **encrypted on-device only** via Android Keystore AES/GCM (`allowBackup="false"`, `usesCleartextTraffic="false"`).
- Password fields and Android permission/package-installer dialogs are blocked by DOT's Accessibility guard.
- Passes Android Lint release checks with **0 security errors**.
- *Note:* Android 13+ automatically shows a standard Restricted Settings / Play Protect prompt for sideloaded apps that use Accessibility — enable it via **App info → ⋮ → Allow restricted settings** once during setup.

## How to use

1. Install **DOT** and unwrap the foil pouch.
2. Paste your free **Gemini API key** from [Google AI Studio](https://aistudio.google.com/apikey).
3. Tap **Enable app access** and turn on **DOT Controls** in Android Accessibility settings.
4. Tap **Start** and speak naturally (Hindi, Hinglish, English, etc.).

## Develop

Set `ANDROID_HOME` (SDK 37, Build Tools 36.0.0+) and `JAVA_HOME` (JDK 17/21).

```sh
./gradlew testDebugUnitTest lintRelease assembleDebug
```

To build a signed release APK, set `DOT_KEYSTORE`, `DOT_KEYSTORE_PASSWORD`, and `DOT_KEY_ALIAS` before running `./gradlew assembleRelease`.

## License & Credits

- Licensed under the [MIT License](LICENSE).
- Based on the UI and Accessibility control architecture of [Joyride](https://github.com/fundotinc/joyride) (Copyright (c) 2026 Thomas Dimson and contributors, MIT License).
- Setup artwork adapted from nOS setup (Copyright 2026 Fun Limited Liability Company, Apache 2.0 — see `app/src/main/assets/licenses/nos-setup.txt`).
