# Changelog

## 3.6.0 · version code 23 (unreleased)

- Use bundled Hindi and English TinyASR models for all microphone input. Live sends recognized text to Gemini.
- Review Quick Commands by default unless immediate execution was enabled.

## 3.5.2 · version code 21

- Match short spoken names against the most recent outgoing call, including unanswered attempts.
- Use the same call dispatcher in Quick Commands, wake mode and Live. Ignore a duplicate number for five seconds.

## 3.5.1 · version code 20

- Verify the foreground app and WhatsApp conversation before reporting success. Use a contact name or the position of a visible chat.
- Show local status for recognized device commands instead of premature spoken confirmations.
- Validate saved screenshot dimensions and format, recover from capture timeouts and continue listening in wake mode after supported commands.

## 3.5.0 · version code 19

This update combines the following work in one Android build. The intermediate versions below group changes by milestone. No tags or release assets have been published for these milestones.

| Milestone | Where to try it |
| --- | --- |
| 2.8 | Quick Commands understands sequences. Routines can run a reviewed plan and schedule daily reminders. A single media-volume step can be authorised in advance. |
| 2.9 | Notes & Memory supports encrypted facts and JSON export. Ask offline uses local answers and optional Gemini Nano on compatible hardware. |
| 3.0 | Studio adds gradient cards, a local briefing, speech input levels, voice, language, speed, cursor size and reduced motion. Live shows activity states and avoids encoding unchanged screens. |
| 3.1 | Laptop Remote adds the paired Windows Bluetooth companion, including voice commands with confirmation. |
| 3.2 | Routines adds Teach Mode for recording individual Quick Commands. Screen Tutor highlights targets while the user acts. |
| 3.5 | Usage & Limits adds Developer Mode and local error hints. Privacy & Security adds protective controls and a daily briefing preference. |

The follow-up reliability changes shorten local step delays, preserve failed steps for retry, move expensive lookups and screen encoding off the UI thread, and let voice playback drain before pausing. Use the updated Windows companion with this source. It confirms command handling and stops on a lost acknowledgement.

See [the 3.5 guide](docs/TESTING-3.5.md) for the scope, verification steps and signing information.

## 2.6.0 · published baseline · version code 16

Direct calling, speaker and volume controls, simplified Studio, protected-app checks and verified APK downloads. Notification listener access was removed.

## 2.5.0 · Dot Studio · version code 14

Open **••• → Dot Studio** when Live is stopped, or **Dot Studio · Offline tools** on the API key screen. These milestones describe the source changes included in one update. They are not six separate signed APK releases.

| Milestone | What to try |
| --- | --- |
| 1.6.0 | Choose a Live voice and playback speed, a personality, AMOLED Studio, cursor tint, size and starting position. The shaded orb animates while listening, thinking or reading a summary. |
| 1.7.0 | Edit or delete your profile, favourite names, habits and notes. Saving the last Live question and sending saved context are separate opt-ins. Review reminders in Clock. |
| 1.8.0 | Type a calculation, timer, app launch, volume, torch or note command. Dictate once or explicitly start a local wake session. Say your phrase and command together, then review the result. |
| 1.9.0 | Customize morning, driving, night, study, busy and custom routines. Steps are user-triggered. DND opens system controls. Inspect active WhatsApp alerts, optionally include other message alerts, prioritize names, read a summary aloud and edit a reply before sharing. |
| 2.0.0 | Use your own provider keys for Gemini, OpenAI, Claude or Groq text requests. Ask Gemini about a selected screenshot or camera preview. Check or download Gemini Nano on compatible phones. Review the daily budget, private mode, action history and app lock. Live uses Gemini only. |
| 2.5.0 | Pair a computer in Android Bluetooth settings, select it in Dot Connect and use the six media controls. The HID connection closes on leaving the page. No desktop agent or shell is involved. |

### Boundaries and permissions

- Wake listening uses the phone's on-device recognizer with a visible microphone notification. It stops on screen off, after one match, or after five minutes (one minute in battery saver). Headset routing depends on Android and the recognizer. If unsupported, use typed commands.
- Notification access is broad. Dot queries active message alerts on demand. Pattern filters can miss sensitive content. The digest is not an unread conversation count. Replies open Android's share chooser. Calls open the dialer.
- Live asks for approval before taps, keyboard input, camera actions, gallery actions and contact calls. Review the target before accepting. Stop sharing before sensitive screens. App-name and password detection cannot identify every protected screen.
- Private mode blocks new cloud questions, Live, wake listening, summaries and activity recording. Existing notes and saved keys remain. A request already sent cannot be recalled. This is not a device-wide network block.
- Cloud usage counts a Studio request or Live session as one attempt. A configurable rupee rate gives a rough estimate. Traffic is per app and battery drop is for the entire device during those intervals. Overlapping intervals can inflate totals.
- Test on your phone before relying on lock, audio, notification, accessibility, camera, AI or Bluetooth behavior. Use the original signing key for an in-place upgrade.

## 0.1.27

- Install the same APK on 32-bit and 64-bit ARM phones running Android 13 or later.
- Pens and captions now use Skydive’s desktop color palette. Orange and pink no longer appear blue.

## 0.1.26

- Choose **••• → Mute microphone** while connecting or during a session. Screen sharing and control continue while muted.
- Show “Skydive usage limit reached” when the service reports a usage limit.
- Fix a disconnect that could happen when the video encoder delivered two frames in the same millisecond.

## 0.1.25

- Switch ChatGPT accounts or workspaces from the **•••** menu. Joyride now sends
  the selected workspace ID when starting a Skydive session, if available.

- Show an English Galaxy walkthrough only in the existing help video area after returning
  from Accessibility with the service off. Keep Joy and the app icons on the introduction
  and retry screens. Allow a direct return to Accessibility if no restriction warning appeared.
- Label debug builds **Joyride Dev** and their accessibility service **Joyride Controls (Dev)**.
- Match the Galaxy menu icons, adjacent rows and spacing to Android 13–17 examples.
  Scroll to Installed apps and center the animated highlight on each target.
