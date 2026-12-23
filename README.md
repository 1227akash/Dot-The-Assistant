[![Dot — Voice and screen assistant for Android. Founded and built by Akash Tiwari. Website screenshot and Android Home mockup.](docs/banner.webp)](https://1227akash.github.io/Dot-The-Assistant/)

# Dot — The Assistant

**[Visit the website](https://1227akash.github.io/Dot-The-Assistant/) · [Download the latest APK](https://github.com/1227akash/Dot-The-Assistant/releases/latest) · [Try the interactive demo](https://1227akash.github.io/Dot-The-Assistant/#overview)**

Dot helps you use your Android phone by voice. Ask it to open an app, find a chat or draft a message in Hindi, Hinglish or English. During a live session, Dot uses Google’s Gemini Live API to understand what you say and what’s on the screen you share.

**Founded & built by [Akash Tiwari](https://github.com/1227akash).** The banner pairs a screenshot of the live website with a mockup of the Android Home screen. The logo comes from the [original app artwork](app/src/main/res/drawable-nodpi/cursor.png).

## Dot Studio (`v2.5.1`)

Open **••• → Dot Studio** outside a Live session, or choose **Dot Studio · Offline tools** during key setup. Start with a local command such as `timer 10` or `note Buy milk`. You can also configure personal context, guided routines, BYOK text chat (Gemini, OpenAI, Claude, Groq), image questions, optional message summaries and a Bluetooth media remote. See the [feature guide and limitations](CHANGELOG.md) for setup and privacy details.

> **v2.5.1 highlights:** Normal app actions execute directly (no repetitive `"Allow one Dot action?"` popup), direct contact calling when permitted, and a lighter **1.40 MB** APK with `Look & voice` and `On-device AI` removed.

## What you can say

| Try saying | What Dot can do |
| --- | --- |
| “WhatsApp pe Riya ko likho, main 10 minute mein aa raha hoon.” | Find a chat and type a draft in Roman Hinglish. Check the name and message before sending. |
| “Open Maps” or “Go back” | Find an installed app, scroll or navigate with DOT Controls. |
| “Switch to the front camera” | Open camera controls, take a photo or switch lenses in supported apps. |
| “Show my latest screenshot” | Find recent media when you grant access. |
| “Call Aarav” | Look up a contact and open the dialer for confirmation. |

## Get started

For Live, use an **Android 13+ ARM phone** (32-bit or 64-bit), internet access and a Gemini API key. Typed local tools need no key. No PC or separate Dot server is required. Google’s model availability, quotas and charges may vary.

1. Open [GitHub Releases](https://github.com/1227akash/Dot-The-Assistant/releases/latest). Choose the **.apk** asset and review Android’s installation prompts. The **.sha256** file is the checksum.
2. Launch Dot, drag the blue dot to open the pouch and enter your own [Google AI Studio API key](https://aistudio.google.com/apikey) in the app. Keep it out of screenshots, public issues and commits.
3. If you want Dot to tap and type, review **Enable app access → DOT Controls** in Android Accessibility. Read any Android security warnings before deciding whether to grant access.
4. Tap **Start**, review the microphone and screen-sharing prompts, then try “Open Maps.” Tap **Stop** when finished.

## Privacy and permissions

Dot can read shared content and take actions on your behalf. AI can choose the wrong item. Check the recipient before a message or call and review any file changes. Stop sharing before opening banking, password or verification screens.

| Access | How Dot uses it |
| --- | --- |
| Microphone and screen sharing | Sends live audio and shared screen images to Gemini Live. Tool results can include on-screen text. Review [Google’s API terms](https://ai.google.dev/gemini-api/terms). |
| Accessibility | Reads interface elements and performs actions such as taps, scrolling and typing. You can disable DOT Controls in Android Settings. |
| Contacts and media | Enables contact lookup and gallery features. Only grant the access you need. |
| API key | Studio uses separate keys for each provider. Gemini and Live use the same Google key. The saved copy is encrypted with AES-GCM using Android Keystore. Manage keys in Studio → AI & Vision. |

The [app manifest](app/src/main/AndroidManifest.xml) disables app backup and cleartext network traffic. The [updater](app/src/main/java/com/akash/dot/AppUpdater.kt) checks GitHub Releases and compares SHA-256 when a checksum is available. Android handles installation. These safeguards do not guarantee that every action is safe.

## Make it yours

Open **••• → Settings** to switch between light, dark and system appearance, choose one of six launcher colours, adjust spoken responses and captions, manage your key or check for updates. A Quick Settings tile and Home Screen widget give you quicker access.

<details>
<summary>Implementation notes</summary>

- The audio pipeline uses 30 ms microphone chunks, automatic voice detection, transcription, buffered 24 kHz playback and audio focus handling.
- Screen controls include text matching, element lookup, tap, swipe and Back. Camera and gallery actions depend on the interface exposed by the target app.
- The release build uses resource shrinking and R8. The app checks for updates on resume with a ten-minute cooldown.
- The interactive website demo uses scripted examples. It does not access a microphone, send messages or request an API key.

</details>

## Develop

Set `ANDROID_HOME` (SDK 37, Build Tools 36.0.0+) and `JAVA_HOME` (JDK 17/21).

```sh
./gradlew testDebugUnitTest lintRelease assembleDebug
```

To build a signed release APK, set `DOT_KEYSTORE`, `DOT_KEYSTORE_PASSWORD`, and `DOT_KEY_ALIAS` before running `./gradlew assembleRelease`.

The [website](docs/) uses plain HTML, CSS and JavaScript. Run `python -m http.server 8080 --directory docs` from the repository root to preview it. GitHub Pages publishes the `docs` directory on `main`.

## License & Credits

- Licensed under the [MIT License](LICENSE).
- Based on the UI and Accessibility control architecture of [Joyride](https://github.com/fundotinc/joyride) (Copyright (c) 2026 Thomas Dimson and contributors, MIT License).
- Setup artwork adapted from nOS setup (Copyright 2026 Fun Limited Liability Company, Apache 2.0 — see `app/src/main/assets/licenses/nos-setup.txt`).

- Website typography uses [Manrope](docs/OFL.txt) under the SIL Open Font License.
