# Skyfall for Windows 0.9.5

![The floating Skyfall bar in Computer mode](docs/Bar.png)

Start with a goal in your own words. Skyfall uses a local Ollama model and Windows input. The floating bar and the full **Workspace** share your draft, conversation and controls. The x64 application runs without an installer, WSA, phone or USB connection.

## First use

1. Start the Windows executable on an unlocked desktop. This build is unsigned. It checks Ollama at `http://127.0.0.1:11434`. Ollama and the model weights are separate from the app. The local preset is `skyfall-qwen3vl-iq4:latest`, a custom name for Qwen3 VL 8B. If your installed vision model has another name, pick it from the model menu. Skyfall loads the model when needed. Opening the bar or making a direct app request does not preload it.
2. To try a simple task, open a blank local document. Press **Ctrl + Alt + Space** while that window is in front, or use **Choose window**. Check the preview. In **Computer**, ask “Put the words Blue lake in this empty note. Leave it unsaved.” Talk or type, then press Enter. Use Shift + Enter for a new line.
3. **Amber means the mouse is yours.** Move to the button, review the proposed action and click to approve, or press **Ctrl + Enter** in Skyfall. Release the button and let the pointer rest briefly. **Ctrl + Alt + S** stops work even while Skyfall waits. Check the displayed shortcut if another app already uses it.
4. For a voice conversation, choose **Chat → Talk live** and wait for Listening. Speak a question and pause. Use **End talk** or Esc when finished. Use **Settings → Diagnostics → Run check** to verify model, speech and shortcut availability. This check uses no microphone or screen capture.

## Xbox game searches

In **Computer → Auto**, give Skyfall the end goal. It shows progress in the control border and activity log. **Review** remains available if you want to check individual steps.

| Ask Skyfall | What happens |
| --- | --- |
| “Install Halo Infinite” or “Download Halo Infinite” | If there is one matching installed Windows package, Skyfall opens it. The same rule works for supported built-in apps. |
| “Go to the Xbox app and install Halo Infinite” | Skyfall checks the exact game in Xbox. If it is playable, Skyfall chooses local **Play** or **Launch**. Otherwise your explicit install or download request lets Skyfall press a verified **Install** or **Download** button for that free or owned game once. |
| “Open Halo Infinite on Xbox” | Launch only. Skyfall will not start a new installation. |
| “Find Halo Infinite in Xbox” or “Open Xbox and find Halo Infinite. Stop at Install.” | Show the game page and report the primary button. No install or launch. |

The progress badge tells you when Skyfall is checking this PC, searching Xbox, verifying the title or opening the game. Once it requests launch, the mouse is yours. Skyfall checks for a separate app window and sends no game input. When a verified copy is already running, Skyfall can bring it forward. For installation it reports whether Xbox shows progress or still needs attention. Purchases, subscriptions, cloud gaming, updates, license terms, OS prompts, drive choices and optional content stay with you. An install request never authorizes a different title or edition.

Skyfall can follow “Find Halo Infinite in Xbox” with “Play it” in the same conversation. An installation still needs the actual title. Direct requests like “Install Halo Infinite. If it’s already installed, just open it.” work without a scripted sequence of clicks.

When a new game or Windows package needs to open, Skyfall checks the [local Ollama model list](https://docs.ollama.com/api/ps) and asks to [release its dedicated preset from memory](https://docs.ollama.com/faq#how-do-i-keep-a-model-loaded-in-memory-or-make-it-unload-immediately) if present. This frees graphics memory for the other app. The model stays installed. The first subsequent model request can take longer while Ollama loads it again. This affects the shared cache for `skyfall-qwen3vl-iq4:latest` only. Other model names and server settings stay untouched.

A window can open well before a game reaches its menu. Skyfall reports when a stable window appears and continues to check its presence for two minutes using window metadata only. If the window disappears, Skyfall allows eight seconds for a replacement and reports a loss without retrying. A new request, a new conversation or exiting Skyfall retires the check. A window match alone cannot verify a playable menu.

For a direct app request, Skyfall resolves an exact display name from [Windows app registrations](https://learn.microsoft.com/en-us/windows/configuration/store/find-aumid) and asks Windows to [activate the installed package](https://learn.microsoft.com/en-us/windows/win32/api/shobjidl_core/nf-shobjidl_core-iapplicationactivationmanager-activateapplication) with no arguments. This path covers packaged apps and the built-in launchers below. It does not fetch installers from the web or run arbitrary desktop shortcuts. Name the Xbox app for catalog installation.

The game search replaces any previous Xbox search text. Skyfall verifies the Xbox window, the embedded search field and its contents before submitting. It checks the **Games** tab and exact title, then reads the labels below the matching cover images with Windows text recognition. The temporary images stay in memory on this PC. The local Ollama model can extract a title from a paraphrase. It receives no Xbox screen images for this task. The Xbox app itself sends your search to its catalog.

Use the English Xbox interface and a large enough window to show the entire game card. Skyfall stops if the title, edition, window or control is unclear. A game that is offscreen, paid only, bundled, listed under a different spelling or missing readable labels may require manual selection. For the main button, it checks the game heading and the visible action twice. When space permits, the floating bar moves clear of both. The bar’s **Log** records the steps. The review count appears below the reply.

## App selection and approvals

Auto can open a supported app you name without asking again to use the same preview. For example, “Open Paint” uses the registered launcher and confirms the foreground app without sending a screenshot to a model. An explicit Xbox request supersedes an old File Explorer preview. Skyfall asks you to choose a window when several match, and stops if the named app is unavailable. Windows still controls app access and system dialogs.

Movement toward an approval stays separate from taking over during an action. An early reach during planning holds the next action for review. After approval, Skyfall waits for the buttons and shortcut keys to be released and for the cursor to rest for at least 320 ms. It sets the starting position there. If focus leaves Skyfall during that handoff or input continues for ten seconds, it stops before issuing the next action.

See the [Windows test results and limits](TESTING.md) for the confirmation, voice and multi-app checks.

## The bar

Drag the icon to move the bar. Collapse it with the chevron, pin it, or switch between Night and Day under **Settings → General**. The theme applies to the bar. **Workspace** opens the large conversation, preview and coding interface with the Skyfall meteor banner. **Floating bar** returns to the small window. Launch with `--workspace` or `--bar` to choose a view explicitly.

| Shortcut | Effect |
| --- | --- |
| Ctrl + Alt + F | Bring back the bar while idle, when the shortcut is available. |
| Ctrl + Alt + Space | In Computer, Guide or Watch, select the foreground window and preserve your draft. No request is sent. |
| Ctrl + Alt + S | Stop a task or listening. If this is taken, use **Ctrl + Alt + Shift + S** when displayed. |
| Ctrl + Enter | Approve the current Computer step while the review is visible in the active Skyfall window. |
| Esc | Stop inside Skyfall. This also clears guide marks and disables wake. |

Only the registered shortcuts work globally. Running a second copy can occupy a shortcut. If neither global stop shortcut is free, Computer falls back to Review.

## Choose a mode

**Computer** works with one target at a time. Windows launchers include Calculator, Paint, Notepad, File Explorer, Microsoft Edge and Xbox when installed and recognized. Choose a running window for other apps. Skyfall can switch windows, point, click, double-click, right-click, drag, scroll, type one line in a field and use supported navigation and editing keys. It reads the result between actions.

![Blue and violet edges during Computer control, illustrated with a synthetic test window](docs/Glow.png)

- **Blue and violet** indicate control. Moving the pointer more than 12 pixels during an active step stops work. If you move while Skyfall is planning, the next proposed input waits for your approval. Switching foreground windows can stop the task. The global stop shortcut works throughout.
- **Amber** pauses input. **Allow window** includes the named window and its preview in this task. **Remember this window until Skyfall closes** optionally reuses that specific window in later tasks. **Planner → Forget windows** clears those choices. Skyfall checks the window, process, hosted app and title again. **Approve step** applies only to the shown action. **Cancel** declines.
- **Auto** handles explicit supported app requests, routine navigation and eligible short entries in empty local fields. When the verified Calculator result and named blank local destination are both part of your request, Auto can carry the number over directly. Other transfers, unrecognized windows, overwrites, purchases, other installs, submissions and uncertain points can require review or a manual step. **Review** lets you check proposed actions individually.
- **Planner** offers Fast or Detailed, three input speeds, and 4, 12 or 24 actions. Fast can use one model decision for up to five page moves, a short calculation or a named blank field. It rechecks the window, control and result between steps. Detailed and Review use the visual planner. The default ceiling is 24 steps or nine minutes. Reviews expire after 90 seconds. A new destination, changed preview or unexpected result can pause or stop a task.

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

Use 64-bit PowerShell on Windows with .NET Framework 4.8, WPF and System.Speech. The build references the Windows Runtime metadata under `%WINDIR%\System32\WinMetadata` for local text recognition. Keep [LICENSE](LICENSE) with the package. The Windows build is independent of Gradle and Android.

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
