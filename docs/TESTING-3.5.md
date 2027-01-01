# Dot 3.5.0 · build and device checks

Open **Dot Studio** from the three-dot menu outside Live. Quick Commands works without a cloud key. Live sessions still require a Gemini key, shared screen and microphone. Use a test account and sample data for UI testing.

## Check each feature

| Area | Try this | Expected outcome |
| --- | --- | --- |
| Quick Commands | Enter `time phir 24 × 8 फिर timer 10`. Review, pause after the first step, then resume. | The second answer is 192. The timer opens the system clock. Cancel discards pending steps. |
| Routines | Choose Custom, enter `media volume 25%` and schedule it a few minutes ahead. Check the confirmation, then cancel when finished. | Android may defer the alarm. It adjusts only media volume, including while locked. Other routines send a review notification. Private mode skips that day's run. Editing and saving an automatic routine cancels its schedule. |
| Notes & Memory | Run `remember laptop = Windows 11`, confirm and ask `Mera laptop kya hai?`. Edit, export, then delete it. | Recall works offline. The export contains named facts only and is unencrypted. Store it privately. |
| Offline AI | Try `battery` in airplane mode. On supported hardware prepare Nano with Wi-Fi, then try a short general question offline. | Device commands work independently of the model. No automatic cloud fallback. |
| Voice & motion | Choose hi-IN in Dictation language and test Hindi offline in airplane mode. Use Speak once. Change voice and speed, then start Live. | Input bars follow microphone levels when the recognizer reports them. The cursor reflects microphone, playback and tool states. Reduced motion disables idle rocking. |
| Laptop Remote | Follow [the companion instructions](../desktop/README.md). Try Speak a Windows command → Next slide. | Review the command on Android. PowerPoint or Impress should be focused on the PC. Switching apps disconnects the link. |
| Teach Mode | Routines → Start a new demonstration. Run `time` then `battery` individually. Finish, name it `focus`, save and run `run focus`. | Review both steps before replay. Teaching records commands, not arbitrary gestures or background activity. Limit 20 lessons, 12 steps each. |
| Screen Tutor | Quick Commands → Screen Tutor. Start a fresh Live session and ask where to tap. | Dot can describe, point and highlight. It should never inject a tap, swipe, key or text, open apps or call anyone in this mode. Screen content still goes to Gemini. |
| Developer Mode | Usage & Limits → Latest commits, Open pull requests or Latest GitHub Actions run. Try a public project.vercel.app or service.onrender.com host. | The app reads public metadata on request. The HTTP check reports reachability, not the provider's private deployment state. Private mode blocks these checks. |
| Tech Mode | Paste a sample NullPointerException into local diagnostics. | A rule-based troubleshooting hint appears without uploading the log. |
| Protective Assistant | Enable it in Privacy & Security. Try a local contact call, then request a Live coordinate tap. | Local calls open the dialer. Live direct calls, raw coordinate taps and selected sensitive actions are blocked. Label matching cannot recognise every risky action. Use Screen Tutor for read-only guidance. |
| Local briefing | Enter `briefing` or open Studio. | Date and battery, next Android alarm and daily cloud allowance appear when available. Battery below or equal to 20% adds an offline suggestion. |

## Response and reliability checks

- Run three arithmetic steps and check that each appears in order. The configured delay between completed local steps is 160 ms. This is a scheduling interval, not a device benchmark. A failed step shows Retry and holds the rest of the plan. Opening an external app pauses before the next step.
- Edit a routine without saving and check that each numbered button reflects the new text. During teaching, try an unknown command. It should not be added to the lesson.
- Create two sample contacts with the same name and different numbers. Dot should request a more specific name. An unambiguous first name of at least three characters can call directly. Other partial matches open the dialer for review. Test with dummy numbers only.
- When rescheduling or cancelling a routine, verify that the old alarm is ignored. An automatic volume change more than an hour late becomes a review notification.
- Check a one-word Live answer, a long answer and an interruption. Verify the final syllable plays before the listening indicator returns. Switch apps during guidance and confirm an old target is discarded.
- Enable reduced motion and check the cursor near each corner, including at 125% size. Rotate the display and stop Live during a screen update.
- Use matching phone and desktop sources. Check connection loss, missing acknowledgement and slide commands with and without presentation focus.
- Test memory lookup with more than ten facts, then start another Developer Mode check before the previous request finishes. Results must belong to the latest request.

## Windows build

Use JDK 21, Android platform 37.0, Build Tools 36.0.0 and the checked-in Gradle wrapper. Configure ANDROID_HOME and JAVA_HOME first. From the root in PowerShell run

```powershell
.\gradlew.bat testDebugUnitTest lintRelease assembleDebug assembleRelease
Push-Location desktop
py -3 -m unittest
Pop-Location
```

An unsigned release APK is expected when DOT_KEYSTORE is unset. The debug APK uses a different app ID. Neither command publishes a release. Before distributing an update, use the original keystore via DOT_KEYSTORE, DOT_KEYSTORE_PASSWORD, DOT_KEY_ALIAS and DOT_KEY_PASSWORD outside Git. Never commit private keys, passwords, API keys or exported facts.

Check the signed artifact using Android Build Tools, replacing the file name with the actual signed APK.

```powershell
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --verbose --print-certs .\app\build\outputs\apk\release\app-release.apk
```

The published v2.6.0 certificate SHA-256 is `39f5500a5fbb6abb9812cb02a342a9589fcaeb51d5dc7dbc1031489e1412ca50`. Confirm matching signing identity and an in-place upgrade on a test device before distribution. Verify retained routines and notes. Generate the matching .apk.sha256 file for the updater if publishing later.

## Voice dispatch on a test phone

Use dedicated test contacts and accounts you control. Disable carrier sending unless intentionally testing a chargeable SMS.

1. Select Hindi or English (India), grant microphone access and start Speak once. Pause briefly between words. Check that only the final result runs once. Compare with instant execution disabled and with a notification opened later.
2. Test a unique first name, duplicate numbers under one name, a missing contact and an explicit voice name. Check that a stale mapping cannot call a different partial match.
3. Say “Aman ko message bhejo ki time then call Rahul”. Inspect the WhatsApp recipient and entire text. Verify one Send tap, no call to Rahul and no SMS. Try the same with a missing accessibility service, a changed chat, changed text, a touch, Protective Assistant and screen lock. Expect no automatic tap in each case.
4. In Live compare a draft request with a send request. Repeat in Screen Tutor. Verify that a missing current transcript cannot trigger the message tool. Test WhatsApp unavailable and SMS permission denied separately.
5. Time speech end to first visible action on device. Record the phone model, TinyASR language and WhatsApp version. Host tests do not validate real app view IDs, speech quality, delivery or latency.

## Calls and video selection

- Use controlled contacts named Aman Junior CVRU and Aman. Test prefix matching with a newer unanswered outgoing call and ten older calls to a different number. Reverse the order and repeat with identical labels. Ignore incoming calls. Check denied history, an explicit alias, the wake phrase, a muted Live session and duplicate dispatch. Verify no real calls in automation, and that messages never use call history.
- Test “अमन को कॉल कर” in Quick Commands and Live. Verify direct calls only with permission, an unlocked device and Protective Assistant off.
- Test YouTube in Hindi and English with a named video, an ordinal position, a sponsored result and no match. Verify the selected title and actual playback separately. Touch the screen during loading to cancel selection.
- Check an already playing video with pause and resume. Use Screen Tutor to confirm that selecting video cards remains blocked. Verify that a change of focused window cancels a pending visible-card tap.

## Screen capture device checks

Use a test screen with no private content. Grant screen sharing in Live. Deny access once and verify no capture starts. Repeat with a static page and a moving page.

- Say “take a screenshot”. Inspect the saved PNG for correct boundaries, then try a second screenshot after navigation.
- Say “screen recording on”, wait five seconds while scrolling, then “recording band karo”. Check the ongoing notification, playable silent MP4, restoration of Live screen updates and a second recording. Repeat with a notification stop, rotation, session exit and screen lock.
- Check duplicate starts, an immediate stop, absent storage space, a deleted capture and no previous capture. Verify no unrelated gallery item is substituted.
- Use a consenting test recipient and a harmless page. Say “स्क्रीनशॉट ले के व्हाट्सएप में अमन को भेज दे”. Verify that the new PNG, not an earlier capture, appears in the intended chat exactly once. Repeat with a different view and a saved alias.
- Check a mismatched preview, multiple candidates, a recipient picker, missing Contacts permission, a touch during preview, Private mode and lock. Verify no automatic Send tap. Check manual fallback on a WhatsApp version without exposed preview controls.
- On first launch inspect the blue foil, seam and Dot mark, drag halfway and release, then complete the drag and check onboarding continues.
- Test pause with visible controls and with controls hidden. Check that pause does not resume an already paused player. Verify the existing calling path independently.

## Window screenshot and exact control regression checks

- On Android 13 and 14+, enable DOT Controls, start the wake word, switch to a harmless static page, and say “Hey Dot, take a screenshot”. Inspect the new PNG and dimensions. Repeat from Studio with another app behind it, and from Live.
- Test “स्क्रीनशॉट लेकर यहाँ भेजो” with a receiving app and one that cannot handle images. Verify the current package or chooser, never an unrelated WhatsApp contact. Repeat with Instagram, then cancel before sending.
- Check locked and secure windows, a changed target during capture, rapid repeats and a contact with two numbers. No old screenshot should replace a failed capture.
- Open Brave with Downloads adjacent to the tab switcher. Try “ब्रेव ब्राउज़र खोल के टैब खोलो”, “open tabs” and “new tab”. Verify the selected button, then test duplicate visible labels and a changed window. Neither ambiguity nor a stale node should result in a coordinate tap.

## Command execution checks

- In Live and Quick Commands say “व्हाट्सएप में अमन का मैसेज खोलो”. Use a test contact with a known unique number. Observe the title and composer. Try a changed title, denied Contacts permission, an app lock and a duplicate name. A launch alone must not report a verified chat.
- In a test WhatsApp list with five visible conversations, request positions one through five, returning to Chats each time. Verify top-to-bottom order. Repeat with a missing row and a manual touch while the action is pending. Do not type or send any messages.
- Ask Live to open an unavailable app. Check that no spoken success plays. Follow with a normal question and check that conversational audio resumes.
- With wake listening active, say “Hey Dot, इसका स्क्रीनशॉट ले लो” twice, waiting for each result. Verify two different PNG files. Repeat with screen sharing, a protected window, a delayed provider and insufficient space. A failed save must not report success or share an old file.
