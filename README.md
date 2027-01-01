[![Dot — Voice and screen assistant for Android. Founded and built by Akash Tiwari. Website screenshot and Android Home mockup.](docs/banner.webp)](https://1227akash.github.io/Dot-The-Assistant/)

# Dot — The Assistant

**[Visit the website](https://1227akash.github.io/Dot-The-Assistant/) · [Download the latest APK](https://github.com/1227akash/Dot-The-Assistant/releases/latest) · [Try the interactive demo](https://1227akash.github.io/Dot-The-Assistant/#overview)**

Dot helps you use your Android phone by voice. Ask it to open an app, find a chat, draft or send a message in Hindi, Hinglish or English. During a live session, Dot uses Google’s Gemini Live API to understand what you say and what’s on the screen you share.

**Founded & built by [Akash Tiwari](https://github.com/1227akash).** The banner pairs a screenshot of the live website with a mockup of the Android Home screen. The logo comes from the [original app artwork](app/src/main/res/drawable-nodpi/cursor.png).

## Watch Dot in action

[▶ Watch the 18-second animated demo](https://1227akash.github.io/Dot-The-Assistant/#film) · [Download MP4](https://raw.githubusercontent.com/1227akash/Dot-The-Assistant/main/docs/dot-promo.mp4)

See voice calling, call volume, App Lock and Private Mode. The film has English narration, Hindi on-screen text and optional English captions on the website.

## 3.5.0 · source preview on main

The download links above still point to the published release. For the new source, see the [build and device checklist](docs/TESTING-3.5.md) and [Windows companion](desktop/README.md).

- **Routines** adds daily scheduling and Teach Mode. Save approved steps as a named lesson and replay it with `run focus`.
- **Quick Commands** adds a read-only Screen Tutor switch, voice selection and cursor controls. **Privacy & Security** includes Protective Assistant and briefing preferences.
- **Usage & Limits** includes public GitHub checks, deployment reachability and offline troubleshooting hints.

- **Quick Commands** accepts typed or dictated sequences like `volume 40% phir timer 10`. Separate steps with `then`, `phir`, `फिर` or a semicolon. Put notes last because all remaining words become note text. Review before starting. The Routines panel also supports Run all, Pause, Resume and Cancel. Calls in a plan open the dialer. When a step opens another app, return to Dot to continue. Weather opens a web search.
- **Notes & Memory** stores up to 100 encrypted, searchable facts separately from your profile. Tap a search result to edit it. Try `recall laptop` in Quick Commands. Facts are excluded from automatic cloud personalization.
- **Ask offline** answers time, date, battery, arithmetic and recall queries locally. For general text questions, use **Prepare Gemini Nano** on a supported device. The initial model download may require Wi-Fi and storage. There is no automatic cloud fallback.
- **Live screen sharing** checks for duplicate frames before JPEG encoding, slows checks on static screens and in Android Battery Saver, and refreshes after actions.
- **Live cursor** shows a blue listening ring, purple thinking arc, teal playback bars, amber progress, green check, red error or gray mute indicator. Motion settles between state changes.

## Published Dot Studio (`v2.6.0`)

Open **••• → Dot Studio** outside a Live session, or choose **Dot Studio · Offline tools** during key setup. Simplified into 7 easy-to-understand panels: **Privacy & Security**, **AI & Vision**, **Quick Commands**, **Routines**, **Notes & Memory**, **Usage & Limits**, and **Laptop Remote**. Start with local commands like `call Aman`, `speaker on`, `volume 50%`, `timer 10`, or `note Buy milk`. See the [changelog](CHANGELOG.md) for details.

### Opening WhatsApp chats

With DOT Controls enabled, try “व्हाट्सएप में अमन का मैसेज खोलो” or “open WhatsApp chat with Aman”. Grant Contacts to resolve a saved number or use an exact visible chat name. For “दूसरी चैट खोलो”, start on the WhatsApp Chats list. Positions count visible conversation rows, not individual messages within a thread. A verified result requires a matching conversation header and chat controls. Unsupported WhatsApp layouts can time out.

For recognized chat, screenshot and app-opening commands, Live uses on-screen status instead of an unverified spoken answer. A requested tap is not a verified result.

### Screen capture and playback

Enable DOT Controls in Accessibility. For a single screenshot without Live, start the wake word in Quick Commands, switch to the desired app and say “Hey Dot, स्क्रीनशॉट ले लो” while listening is active. This requires immediate execution and a clear final recognition result. If you run the command from Studio, Dot moves its task to the background and captures the app behind it. Android 14+ uses the active window. Android 13 captures the visible display including overlays. For recording, start Live and approve screen sharing. Capture requires an active, unlocked, permitted screen. Screen Tutor, Private mode and Protective Assistant restrict capture.

| Say | Result |
| --- | --- |
| “स्क्रीनशॉट ले लो” or “take a screenshot” | Save the active view as a PNG in Pictures/Screenshots/Dot. |
| “स्क्रीन रिकॉर्डिंग चालू करो” or “start screen recording” | Record a silent MP4 from the shared display. The microphone remains available for commands. |
| “रिकॉर्डिंग बंद करो” or “stop recording” | Save the clip in Movies/Dot without ending Live. You can also use Stop recording in the session notification. |
| “वीडियो रोक दो” or “pause video” | Request pause from a supported player. Quick Commands also supports the pause media key. |
| “स्क्रीनशॉट ले के व्हाट्सएप में अमन को भेज दे” | Take a new screenshot, save it and open that PNG in WhatsApp for Aman. |
| “अमन को स्क्रीनशॉट भेजो” or “send last recording to Aman” | Share the last saved Dot screenshot or recording with the named WhatsApp contact. |
| “स्क्रीनशॉट लेकर यहाँ भेजो” | Share a fresh screenshot to the current app. Check the chat and tap Send. |
| “इसे यहाँ भेजो” | Share the last saved Dot screenshot to the active app. |
| “स्क्रीनशॉट लेकर इंस्टा पर भेजो” | Open Instagram sharing. Select Direct and the recipient, then send. |
| “Share screenshot” or “share video” | Open the Android share sheet for the last corresponding Dot file. |
| “Call Aman” | Use the existing contact lookup and calling permissions. |

An app can open a recipient picker instead of the current conversation. If it cannot accept a share, use the Android chooser. A share request does not confirm delivery.

In Live, try “ब्रेव ब्राउज़र खोल के टैब खोलो”. Dot checks the tab switcher separately from New tab and Downloads. Screen descriptions group headings, controls, fields and text when exposed by the app. Label actions require one matching accessible control. If it cannot be identified, no adjacent coordinates are tapped.

For a named WhatsApp share, grant Contacts and use a unique contact or set a Voice names alias. With DOT Controls enabled, Dot attempts one Send tap only when the new WhatsApp media preview shows a matching recipient and an identifiable Send button. A touch, timeout or different layout can leave the preview open. Check the chat and attachment before sending manually. A tap does not confirm delivery.

The recording uses the shared screen with encoder-compatible dimensions. Video frames go to the recorder instead of the Live model until you stop. Finish recording before taking a screenshot or sharing a capture. Rotation that resizes the shared display and ending the session stop the recording and attempt to save it. Very short clips may not produce a usable file. Protected screens can be blank or terminate sharing. Voice capture requires a recognized current transcript. Generic gallery sharing remains separate.

### YouTube and visible videos

In Quick Commands or Live, try **YouTube par cricket highlights chalao** or **play cricket highlights on YouTube**. Dot opens YouTube results and looks for a matching card for up to seven seconds. Enable DOT Controls to let Dot select the video. Touch the screen to take over. If Android opens a browser or YouTube exposes no matching card, choose a video yourself.

In Live, say **दूसरा वीडियो चलाओ** or **play the first video** while sharing a list of videos. Dot looks for visible, labelled cards and uses their click actions. If a YouTube card lacks a working click action, Dot can tap within its visible bounds. Resume and pause still use media controls. A tap does not prove the video started playing.

### Voice calls and messages

In **Dot Studio → Quick Commands**, grant Contacts and Phone for calls. Choose your installed dictation language. Use **Voice names** to map the exact spelling your recognizer returns to a saved full name, e.g. `अमन = Aman Verma`. A saved mapping takes priority. Clear its line to remove it. Use a number with country code for WhatsApp.

Enable **Allow direct calls** and **Allow recent call history** in Quick Commands. Say **अम को कॉल कर दे** or **call Ama**. Dot checks the latest 200 outgoing calls on this phone, including unanswered attempts. A name prefix of at least two characters can match a saved contact or a cached call name. The most recent matching number wins even if another number has the same name or more calls. Voice names still take priority. If history access is restricted or no recent call matches, Dot requires a unique complete first name, full name or saved voice name. Messages never use this ranking.

Tap **Speak once** or start the wake word. Keep Quick Commands visible and unlocked. Partial words appear as a preview. Quick Commands shows recognized text for review by default. **Run final voice commands immediately** enables automatic execution. Check this setting after upgrading because existing preferences are kept. While the wake session is listening, a clear wake phrase and call command can place a call directly on an unlocked phone. Other commands may require notification review. For a message, put the recipient first, then the send instruction and text. Words like “then” inside the message are literal. Use one message per command. Live needs a complete current voice transcript to use its message tool.

WhatsApp is the default. Dot opens a chat via a WhatsApp link and uses **DOT Controls** accessibility to try one Send tap only with a matching visible title and identical draft. A changed interface, touch, locked phone or timeout can leave the message for review. Check the conversation before retrying. Protective Assistant and multi-step plans require manual sending. There is no automatic fallback to SMS. Enable optional SMS access only for explicit SMS commands. Neither a tap nor SMS submission proves delivery.

> **v2.6.0 highlights:** Instant direct calling in Hindi, English & Hinglish (`CALL_PHONE`), during-call speakerphone toggle & smart volume control, simplified Dot Studio (removed `Messages`, notification listener & `Task · Ask`), hardened HTTPS/CA/SHA-256 security, expanded banking/UPI protection, bug fixes, and battery optimizations.

## What you can say

| Try saying | What Dot can do |
| --- | --- |
| “Aman ko message bhejo ki main aa raha hoon” | Open WhatsApp and try Send once when the chat and draft match. |
| “Send an SMS to Aman Verma saying I am outside” | Use carrier SMS only when explicitly requested. Charges may apply. |
| “WhatsApp pe Riya ko likho, main 10 minute mein aa raha hoon.” | Find a chat and type a draft in Roman Hinglish. Check the name and message before sending. |
| “Open Maps” or “Go back” | Find an installed app, scroll or navigate with DOT Controls. |
| “Switch to the front camera” | Open camera controls, take a photo or switch lenses in supported apps. |
| “Show my latest screenshot” | Find recent media when you grant access. |
| “Call Aman” / “Aman ko call karo” | Look up Aman locally on-device and dial directly (when Direct calling is allowed). |
| “Speaker me karo” / “Volume 50%” | Switch speakerphone during calls or adjust call/media/ring/alarm volume smoothly. |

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
| Microphone and screen sharing | TinyASR transcribes microphone audio on the phone. Live sends final text and shared screen images to Gemini Live. Tool results can include on-screen text. Review [Google’s API terms](https://ai.google.dev/gemini-api/terms). |
| Accessibility | Reads interface elements and performs actions such as taps, scrolling and typing. You can disable DOT Controls in Android Settings. |
| Phone and SMS | Direct calls need Phone permission. Optional SMS access sends explicitly requested carrier messages. If SMS access is unavailable Dot opens a draft. |
| Optional call history | Checks outgoing numbers and cached names locally for the most recent prefix match. No call log is saved by Dot or sent to the model. |
| Contacts and media | Enables contact lookup and gallery features. Only grant the access you need. |
| API key | Studio uses separate keys for each provider. Gemini and Live use the same Google key. The saved copy is encrypted with AES-GCM using Android Keystore. Manage keys in Studio → AI & Vision. |

The [app manifest](app/src/main/AndroidManifest.xml) disables backups, removes notification-listener access, enforces HTTPS-only system CAs via [network_security_config.xml](app/src/main/res/xml/network_security_config.xml), and restricts exported components. The [updater](app/src/main/java/com/akash/dot/AppUpdater.kt) allows only official GitHub HTTPS hosts and requires SHA-256 verification before Android opens the installer.

## Make it yours

Open **••• → Settings** to switch between light, dark and system appearance, choose one of six launcher colours, adjust spoken responses and captions, manage your key or check for updates. A Quick Settings tile and Home Screen widget give you quicker access.

<details>
<summary>Implementation notes</summary>

- The audio pipeline uses 30 ms microphone chunks, automatic voice detection, transcription, buffered 24 kHz playback and audio focus handling.
- Screen controls include text matching, element lookup, tap, swipe and Back. Camera and gallery actions depend on the interface exposed by the target app.
- The release build uses resource shrinking and R8. The app checks for updates on resume with a ten-minute cooldown.
- The interactive website demo uses scripted examples. It does not access a microphone, send messages or request an API key.

</details>

## Voice input

Speak once, wake listening, Laptop Remote and Live use [TinyASR](https://github.com/dkaraush/tinyasr/tree/caecfc07cc1ebc5cc13337642ae7641c56455a6d) and Silero VAD. Choose **Quick Commands → Dictation language** before starting. Select **hi-IN** for Hindi with English words or **en-IN / en-US** for English. Device default selects Hindi on Hindi phones and English elsewhere. Each session uses one language. Check names and messages before executing commands.

The models are bundled (about 65 MiB compressed) and work offline. Gemini Live replies still require network access and an API key. The APK includes the Apache 2.0 and Silero MIT licenses in assets/tinyasr.

## Develop

Use Linux x86-64 or WSL with Git, gzip, rustup and stable Rust. Install Android NDK 27.2.12479018. The first build fetches pinned TinyASR sources, verifies model hashes and installs both Android Rust targets. Set `ANDROID_HOME` (SDK 37, Build Tools 36.0.0+) and `JAVA_HOME` (JDK 17/21).

```sh
./gradlew testDebugUnitTest lintRelease assembleDebug
```

[Release an APK from GitHub Actions](docs/RELEASE.md) using test, draft or publish mode.

To build a signed release APK locally, set `DOT_KEYSTORE`, `DOT_KEYSTORE_PASSWORD`, and `DOT_KEY_ALIAS` before running `./gradlew assembleRelease`.

The [website](docs/) uses plain HTML, CSS and JavaScript. Run `python -m http.server 8080 --directory docs` from the repository root to preview it. GitHub Pages publishes the `docs` directory on `main`.

## License & Credits

- Licensed under the [MIT License](LICENSE).
- Based on the UI and Accessibility control architecture of [Joyride](https://github.com/fundotinc/joyride) (Copyright (c) 2026 Thomas Dimson and contributors, MIT License).
- Setup artwork adapted from nOS setup (Copyright 2026 Fun Limited Liability Company, Apache 2.0 — see `app/src/main/assets/licenses/nos-setup.txt`).

- Website typography uses [Manrope](docs/OFL.txt) under the SIL Open Font License.
