# DOT — The Assistant

An Android voice & screen assistant powered by the **Gemini Live API** (`gemini-4-live`) — free for anyone with a Google AI Studio API key (no ChatGPT Pro subscription required).

**[Download Latest Release (v1.1.0)](https://github.com/1227akash/Dot-The-Assistant/releases/latest)** — works on 32-bit and 64-bit ARM phones running **Android 13 or later**.

## Features

- **Smooth Gemini Live voice + Reel/video ducking** — jitter-buffered 24 kHz audio output (`THREAD_PRIORITY_URGENT_AUDIO`), hardware echo cancellation & noise suppression, and automatic `AudioFocus` ducking (`AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`) so DOT hears your commands even when Reels/YouTube play loudly.
- **Direct app finder & reliable taps** — new `open_app` / `list_apps` tools with smart fuzzy matching launch any installed app instantly, plus improved 75 ms tap duration and flicker-safe gesture dispatch.
- **Fast responses** — `thinkingLevel: MINIMAL`, fast VAD end-of-speech detection, 40 ms mic streaming chunks, duplicate-frame skipping, and immediate post-action screenshots.
- **Settings** — open **••• → Settings** to:
  - Toggle **Assistant voice ON/OFF**.
  - Toggle **Captions ON/OFF** when assistant voice is off.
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
