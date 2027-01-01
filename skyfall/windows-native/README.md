# Skyfall for Windows 0.9.1

![The floating Skyfall bar in Computer mode](docs/Bar.png)

Start with a goal in your own words. Skyfall uses a local Ollama model and Windows input. The floating bar and the full **Workspace** share your draft, conversation and controls. The x64 application runs without an installer, WSA, phone or USB connection.

## First use

1. Start the Windows executable on an unlocked desktop. This build is unsigned. It checks Ollama at `http://127.0.0.1:11434`. Ollama and the model weights are separate from the app. The local preset is `skyfall-qwen3vl-iq4:latest`, a custom name for Qwen3 VL 8B. If your installed vision model has another name, pick it from the model menu. Skyfall can warm the preset for 15 minutes in Auto.
2. To try a simple task, open a blank local document. Press **Ctrl + Alt + Space** while that window is in front, or use **Choose window**. Check the preview. In **Computer**, ask “Put the words Blue lake in this empty note. Leave it unsaved.” Talk or type, then press Enter. Use Shift + Enter for a new line.
3. Leave the mouse and keyboard alone during a control step. Check any amber review. To stop, use the shortcut shown on the screen or move the pointer while the border is blue. Stop leaves earlier actions in place.
4. For a voice conversation, choose **Chat → Talk live** and wait for Listening. Speak a question and pause. Use **End talk** or Esc when finished. Use **Settings → Diagnostics → Run check** to verify model, speech and shortcut availability. This check uses no microphone or screen capture.

## What changed in 0.9.1

Chat now starts reading phrases as they arrive. In the floating bar, **Talk live** gives you hands-free follow-ups with one click. The mic lets you interrupt a Chat reply. Computer can reuse a short plan across verified steps on simple Windows forms and in Calculator. See the [measured timings and limits](TESTING.md).

## The bar

Drag the icon to move the bar. Collapse it with the chevron, pin it, or switch between Night and Day under **Settings → General**. The theme applies to the bar. **Workspace** opens the large conversation, preview and coding interface with the Skyfall meteor banner. **Floating bar** returns to the small window. Launch with `--workspace` or `--bar` to choose a view explicitly.

| Shortcut | Effect |
| --- | --- |
| Ctrl + Alt + F | Bring back the bar while idle, when the shortcut is available. |
| Ctrl + Alt + Space | In Computer, Guide or Watch, select the foreground window and preserve your draft. No request is sent. |
| Ctrl + Alt + S | Stop a task or listening. If this is taken, use **Ctrl + Alt + Shift + S** when displayed. |
| Esc | Stop inside Skyfall. This also clears guide marks and disables wake. |

Only the registered shortcuts work globally. Running a second copy can occupy a shortcut. If neither global stop shortcut is free, Computer falls back to Review.

## Choose a mode

**Computer** works with a single target at a time. Name a supported launcher or choose an existing window. The workspace can open Calculator, Notepad, Paint and File Explorer when available. Skyfall can switch windows, point, click, double-click, right-click, drag, scroll, type one line in a field and use supported navigation and editing keys. It reads the result between actions.

![Blue and violet edges during Computer control, illustrated with a synthetic test window](docs/Glow.png)

- **Blue and violet** show active control. The border passes clicks through and follows the monitor containing the target. Moving the pointer more than 12 pixels while active signals takeover. A foreground change during planning can also stop work. Ordinary typing alone is unreliable as a stop signal.
- **Amber** pauses input. Check the app, action, text, marker and any proposed transfer value. **Allow window** scopes routine work to that window for the task. **Approve step** applies the specific action. **Cancel** declines. If Skyfall started from the bar it opens the full preview for the review.
- **Auto** handles routine navigation and eligible short entries in empty local fields. It can start Calculator directly when asked. **Review** asks about each proposed input. Overwrites, submissions, uncertain locations and many app changes need a review. Replacing an existing field affects the entire field. Check the old value and destination.
- **Planner** offers Fast or Detailed, three input speeds, and 4, 12 or 24 actions. Fast uses named controls where possible. On a new task, one model decision can cover up to five page moves with a changed heading at each step, text supplied for a named blank field, or a short calculation with an optional reviewed transfer. It checks the window, control and result between steps and stops or replans if they change. A visual task or a more complex screen still needs the vision model. Detailed and Review use the visual planner. The default ceiling is 24 steps or nine minutes. Reviews expire after 90 seconds. Changed previews, focus changes and unverified results can stop a run.

Keep private windows closed. The planner can see app names and information from the chosen window. Leave passwords, payments, sign-in and security prompts to the person at the computer. The app blocks some sensitive targets and checks for visible password fields. These checks cannot identify every sensitive screen. Custom canvases, minimized or elevated windows, unusual dialogs, browser controls and mixed-DPI monitors may be unreliable. A visible change is only evidence of a change. Verify important outcomes.

**Guide** reads a chosen window without sending input. Ask “What’s on this page and where do I go next?” A verified control can be marked with a gold outline, arrow or underline. Marks time out after ten seconds or when focus changes. A covered control can be marked in the preview. Click the preview to enlarge it. Closing the preview with its × releases the window.

![A Guide response on a generated test page](docs/Guide.png)

- **Live** locally refreshes the preview of that selected window at 0.5, 1 or 2 frames per second. It stops when minimized, collapsed, released or after five minutes. A sent question takes a fresh view. Live alone does not continuously prompt the model.
- **Watch** takes a specific request such as “Tell me when the heading says OCEAN and read the number beside it.” Choose the window and send. Watch checks changes and periodically rechecks a still view with the local model. It verifies a reported match against another capture. It ends on a match, a changed window identity, Stop, minimize, two minutes or 12 model checks. It returns to Guide. It can miss brief changes.

**Chat** streams local answers and accepts an optional still image. It has no desktop tools. **Context** adds temporary notes. Save a default only if you want those notes on disk. **Settings → Actions** stores up to eight reusable prompts. Selecting one fills the draft for review. **Log** shows up to 120 recent session entries, with copy and clear controls.

## Voice

![Talk live next to Attach image in Chat](docs/Chat.png)

**For a conversation**, select Chat and press **Talk live** with an empty draft. Wait for Listening. Each clear question goes to local Ollama. Skyfall speaks the first complete phrase while the rest is being generated. The next listening turn starts after the last phrase plays. Tap the mic to cut in, or use **End talk**, Esc or the displayed stop shortcut to end the session. Switching away pauses the conversation. Return and press **Talk live** to restart. The app doesn’t listen over its own speech.

**For one task**, use the mic in Computer. You can still type in the composer, even while a previous answer is playing. Only Chat reads partial replies. Computer announces a result after it finishes checking the task.

![The microphone meter during generated speech](docs/Listening.png)

Tap the mic and wait for Listening. The voice-enabled package can prepare its Vosk English model in the background when Voice is on. Warm-up never starts the microphone. In a quiet room, hands-free Chat can finish a stable utterance after 480 ms of quiet. Computer keeps the regular speech endpoint and the higher recognition threshold. If you prefer the installed recognizer choose **Settings → Voice & wake → Windows**. A build without the pack uses Windows dictation. **Test mic** checks two seconds of levels and discards the audio. **Try voice** checks the selected system voice.

- In Computer a clear spoken goal can start after a pause when the composer is empty and Skyfall is in front. Turn off **Send clear computer goals** to review all transcripts. Uncertain speech and additions to a draft always wait. Check any sensitive steps carefully. Speech recognition can make mistakes.
- The **Chat conversation** and **Guide Q&A** switches under **Settings → Voice & wake** optionally make the regular mic start a conversation for this session. With an empty composer, tap Talk to begin. After a spoken answer Skyfall listens for the next question while it is active. Guide Q&A shares a current view of the selected window with each question. Computer and Watch never start a voice loop.
- **Wake** listens locally for “Hey Skyfall” using an installed English Windows recognizer. Wait for Listening before speaking. Wake can remain armed when minimized. It pauses during dictation and narration. “Stop Skyfall” works only while that recognizer is listening. Use the displayed stop shortcut for dependable interruption. Wake is off at launch.
- **Voice on** reads responses aloud using the selected Windows voice. Use headphones if nearby sound affects dictation. The app uses the default Windows input and playback devices and does not share system audio.

## Code

![Example code review with synthetic source files](docs/CodeReview.png)

Open **Code**, select a file or start with a blank editor, then describe the change. **Add related files** provides up to five read-only references. The editor plus all references can total 14,500 characters. Keep credentials and private content out of the files.

Direct local Ollama is the default. **Switch to OpenCode** uses the detected local installation with the same Ollama model. The app remembers your choice. OpenCode is optional and is configured with external tools denied. No provider account is needed for this path. Review the diff, toggle the full proposal or copy it. **Use code** puts a single proposal into the editor. **Save as…** writes a file. A response with multiple alternatives stays in chat. Skyfall does not execute the proposed code, run a shell or edit other project files.

## Local data and Android

Skyfall sends requests to loopback Ollama. Depending on the mode, requests can contain recent dialogue, context, running app names, window images, visible labels and step descriptions, a selected picture, or source text. Windows previews, conversations and logs live in memory. Clipboard operations and saved files are user actions. Other apps can use their normal online services when controlled.

Preferences, saved prompts, explicitly saved notes and optional request history are plain text under `%LOCALAPPDATA%\SkyfallWindows`. Request history is off by default. Enabling it keeps up to 12 short non-Code requests. Turning it off clears those saved requests. OpenCode uses a separate folder there and may retain requests and code. The voice-enabled build expands the packaged English files under `Speech\vosk-0.3.45-en-0.15` when first prepared. No microphone recording is saved.

Use **Context → Save draft as…** or **Copy draft**. On Android use **Local chat → Drafts** to choose a UTF-8 text file or share an unsent message through the Android share sheet. On Windows use **Import text…** or paste. Drafts allow up to 6,000 UTF-16 code units. Review and send on the destination. Screens, device access and approvals do not sync. The two projects use the same custom model name with different local endpoints.

## Build on x64 Windows

Use .NET Framework 4.8, WPF, System.Speech and PowerShell in this directory. Keep [LICENSE](LICENSE) with the package. The Windows build is independent of Gradle and Android.

```powershell
.\Build.ps1
.\Skyfall.exe
```

For the self-contained English voice option, put the two **unmodified** archives below in one input directory outside the project. The script checks SHA-256 before embedding the files. It performs no download or system installation. See [speech notices](SPEECH-NOTICES.md).

| Local filename | Source and SHA-256 |
| --- | --- |
| `vosk-0.3.45-py3-none-win_amd64.whl` | [Vosk Windows x64 0.3.45](https://pypi.org/project/vosk/0.3.45/#files) · `6994ddc68556c7e5730c3b6f6bad13320e3519b13ce3ed2aa25a86724e7c10ac` |
| `en.zip` | [Vosk small English US 0.15](https://alphacephei.com/vosk/models) · `30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498` |

```powershell
.\Build.ps1 -SpeechDirectory $voice
.\Build.ps1 -SpeechDirectory $voice -Tests -Name SkyfallQA
```

Use `.\CheckCompatibility.ps1 -AndroidProject ..\android` from a complete checkout to compare the default model, endpoint and draft conventions. See [test details and limitations](TESTING.md).
