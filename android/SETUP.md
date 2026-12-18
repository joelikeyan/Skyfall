# Computer-Use for Android 0.2.0

This branch builds one app with package ID `org.computeruse.mobile` and version code 2. It combines the Computer-Use 0.1.0 offline workspace with the Android control stack from Freefall 0.12.8 and the newer-request logic from JoesFreefall 0.12.8-joe.1. Freefall is an independent client. The upstream MIT license is included in this directory. Other platforms still use the original project.

## Keep your drafts

Android requires the installed app and the replacement to share a signing identity. The distributed 0.2.0 preview has a different certificate from the earlier 0.1.0 preview.

1. In 0.1.0 enter `Open my drafts`. Tap **Preview** and **Run plan**.
2. Open each entry, select **Export a copy**, and save it in Documents. Check every saved file in Files. Save unsaved editor text first.
3. Only after checking your files, remove Computer-Use 0.1.0 and install the signed 0.2.0 APK. Removing Computer-Use deletes private data. Leave Freefall and Shizuku installed.
4. In 0.2.0 select **Offline tools → Import draft**. Choose one exported UTF-8 text file at a time. The app saves a new copy without modifying the original. Tap **My drafts** to check the result.

## Use the two modes

**Offline tools** works without an account or screen-control provider. It keeps the original command preview, local editor, private drafts, one-shot on-device speech, Calculator launcher, and temporary screen notes. The offline activity uses a protected window. Return to live control with the top-left button.

**Live control** requires a network connection and an account with access to the experimental Skydive service. It sends screen video, your current request and optional microphone audio to the service. It may consume account usage. The app never needs an API key in a draft or a request.

1. End other live phone-control sessions. Sign in via the in-app ChatGPT device code. Use only the sign-in page shown in the app.
2. Start Shizuku and authorize **Computer-Use**. The existing Freefall grant does not carry over. Open **Settings → Screen control** and select **Shizuku first**. Leave virtual display off for normal phone control.
3. Allow overlay access for the floating controls and notifications for the stop control. The live microphone starts off. Keep locked use and notification summaries off unless you choose to share them.
4. In the request field, type `Open Calculator, clear it, calculate 2 + 2, and report the result. Stop there.` Tap Send. Check the actual display.
5. Send `Open Clock. Tell me which tab is selected. Do not change any alarms.` The new typed instruction starts a new conversation. Reopening the control screen pauses normal screen sharing. **Resume** keeps the current task. **End** terminates it.
6. To inspect an interruption, expand **Session details** and choose **Copy diagnostics**. Clear history when finished. The log excludes task text, screen captures, coordinates, and credentials.

## Recovery and limits

- Temporary network failures, supported service failures including internal_error, and unexpected peer loss get at most two fresh connections per task, after 750 ms and 2 s. Authentication failures, usage limits, safety checks, explicit stops and unknown input outcomes do not restart work.
- During an automatic reconnect, the goal, action list, latest reply, input count and command receipts remain in memory. With live audio enabled the server may have heard a newer instruction. The client reconnects listening for the remaining instruction instead of reissuing the typed task.
- Typed recovery sends the current goal and accepted input categories. Completed command IDs are acknowledged only once per execution. Reissued input with a different ID but an identical operation is suppressed on recovery. A genuinely repeated operation may need a new explicit request. A changed target or a different command can still have the same logical effect. Check consequential actions before continuing.
- Screen comparison looks for changes in two fresh frames using a temporary luminance grid. It ignores the top and bottom margins. Animations may look like changes, and subtle changes may be missed. A change does not prove the intended result. A missing frame stops the task for review.
- A 60-event local history records elapsed times, accepted input counts, action categories, control route, visual checks and retry reasons. Only the redacted history and counts survive process death. Android process restarts never replay a task. Starting another task replaces this history.

## Build

Use JDK 21, Android SDK platform 37.1 and Build Tools 37.0.0. From this directory run

```sh
./gradlew --no-daemon :app:ktlintCheck :app:lintDebug :app:testDebugUnitTest :app:assembleRelease
```

For release signing, configure ANDROID_KEYSTORE_FILE, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS and ANDROID_KEY_PASSWORD privately. Keep one signing identity and a separate encrypted backup for all builds you plan to upgrade in place. No keystores or credentials belong in this repository. The release output is unsigned if those variables are unset. Use a higher version code for subsequent upgrades. The upstream desktop and publication scripts are not part of this build.

```sh
apksigner verify --verbose --print-certs app/build/outputs/apk/release/app-release.apk
zipalign -c -P 16 4 app/build/outputs/apk/release/app-release.apk
```
