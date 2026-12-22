# Skyfall 0.3.0

[![Skyfall over a moonlit lake during a meteor shower](brand/skyfall.png)](https://github.com/joelikeyan/Skyfall)

**[Skyfall](https://github.com/joelikeyan/Skyfall) is a local AI assistant for Android and Windows by [Joe (@joelikeyan)](https://github.com/joelikeyan).** It puts a movable prompt and click-through ink over your apps. Speak or type a request to draw offline, read a screen or operate an app. On phone and local Ollama work without an account.

## Try ink on a Pixel first

1. Install the **Skyfall Android test APK** on Android 12 or newer. The app ID is `io.github.joelikeyan.skyfall`.
2. Open Skyfall and tap **Tap here** through the yellow ink. A counter confirms that the underlying control received the tap. This screen works without permissions.
3. Choose **Enable floating bar**, select Skyfall in Android settings, and allow display over other apps. Return to Skyfall. Use **Start floating bar** if needed. Allow notifications if you want a Close action in the notification shade.
4. Open a harmless app. Tap **Ink** to draw an arrow, box, underline and label. Tap Ink again to clear. Drag the shooting star to move the bar. Tap it to collapse or expand. Use **×** to close it.

Android may hide overlays on secure screens. Turning the display off ends the overlay session.

## Control Android offline

New Android installs start with **On phone**. If you previously saved an Ollama model, select **On phone → Save preferences** to switch. Under **Screen tools**, open Android Accessibility settings and enable **Skyfall screen tools**. Return to the floating bar and tap the mode button to change modes. No computer, root, ADB, model or terminal is needed.

| Mode | Try | Expected result |
| --- | --- | --- |
| Guide | “Read the screen” | List the visible labels and numbers reported by Android |
| Guide | “Point to Search” | Draw a box around the matching control |
| Act | “Open Calculator” | Open the one launcher entry named Calculator |
| Act | “Tap Search” or “Long press Search” | Activate the matching control |
| Act | `Tap Search then type "hello"` | Check the screen after tapping, then insert one line |
| Act | “Tap #3” | Use control 3 on the current screen. Check the list again if the screen changes |
| Act | “Scroll down”, “Go back”, “Go home”, “Show recent apps” | Navigate the phone |

**On phone** uses English command patterns and Android accessibility labels. Use up to five steps separated by “then”. It can’t see unlabeled canvas content, images or games through this interface. A password screen, ambiguous target or changed screen can stop the task. Label matches and action effects depend on what the app reports.

## Use a signed-in phone agent

The floating bar stays in Skyfall. A separate terminal on the **same phone** runs the CLI. Skyfall includes the [runner](android/src/main/assets/skyfall-phone.mjs). It does not bundle a Linux distribution, intercept login codes or import accounts. An internet connection and access to the provider may be required. Usage counts against the CLI’s configured plan or API account. Check billing before connecting.

1. In a trusted phone Linux environment with Node.js 20 or newer, install the CLI and sign in using its own interface. Verify it answers a simple request in that terminal. [Buddy’s setup guide](https://github.com/ghorbelhamdi/buddy-android/blob/main/docs/GUIDE.md) explains its built-in Linux and CLI setup. Use a dedicated profile with unrelated tools, MCP servers, hooks and other phone automation disabled.
2. In Skyfall’s **Phone assistant** settings, choose the same provider and tap **Save phone runner**. Save the file as `skyfall-phone.mjs`. It contains no credentials.
3. In Buddy, use **Files → Workspace → Upload files** to import the file. Open **Sessions → Terminal** and run `node /root/.buddy/work/skyfall-phone.mjs` if saved at the workspace root. In another terminal, run `node skyfall-phone.mjs` from the folder containing the file. Confirm the terminal lists the CLI you chose.
4. Paste the private pairing key into Skyfall, select **Save preferences** and tap **Connect** on the bar. Keep the terminal running. Connection checks pairing and CLI availability. Try “What is 7 times 8?” in **Text** to test the account before sharing a screen.
5. In a harmless app, try “Which options are visible here?” in **Guide** and “Tap the search field and type hello” in **Act**. Supervise actions. Tap **Stop** to cancel the current task. **Disconnect** ends the bar connection. Ctrl+C in the terminal stops the runner. A restart generates a new key. Saving **On phone** or **Ollama** clears the saved key.

| Skyfall option | Executable | Reply format |
| --- | --- | --- |
| Codex | `codex exec` | JSON agent message |
| OpenCode | `opencode run` | JSON text event |
| Antigravity (Gemini) | `agy -p` | Stream JSON result |
| Grok | `grok -p` | Streaming messages result |

**Data sharing** · Skyfall sends your prompt, instructions and prior task steps to the CLI. Guide and Act also send visible labels and control states. The CLI may forward them to its provider or retain its own history. The phone runner receives no screenshot, Android handle or clipboard. Close sensitive apps before use. This is a separate privacy choice from using local Ollama.

## Try ink on Windows

Extract the entire Windows x64 ZIP. Open **Skyfall.cmd** in the extracted Skyfall folder. The bundled build includes a Java runtime. Try **Ink** over an empty Notepad window on the primary display. Drag or click the logo as on Android. For a desktop shortcut to **Skyfall.cmd**, use the included **Skyfall.ico** under **Properties → Shortcut → Change Icon**.

## Connect the local model

Use a recent version of [Ollama for Windows](https://ollama.com/download/windows) with structured outputs and a local vision model. The default is Gemma 3 12B. Download the weights once on the laptop.

```powershell
ollama pull gemma3:12b
ollama list
```

Keep Ollama running on `127.0.0.1:11434`. The Windows bar can connect directly. To choose another installed model, open **Settings** (the sliders on Android), enter its exact tag and save. Text-only models support Text mode. Inference speed and GPU use depend on your hardware and Ollama configuration. Check `ollama ps` while a request runs.

Only for the laptop Ollama option, select **Ollama** in Skyfall and save. On the laptop, install [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) on Windows, turn on USB debugging, connect a data cable, and trust only your own laptop. From a terminal with adb on PATH and one authorized device attached, run the following.

```powershell
adb devices
adb reverse tcp:11434 tcp:11434
```

Press **Connect** in the bar. It checks the model metadata. The first prompt may take longer while Ollama loads the model. Repeat the reverse command after reconnecting USB. No LAN listener or firewall rule is needed. The reverse mapping makes the laptop's local port accessible to other apps on that phone as well. Remove it when finished and turn off USB debugging if you no longer need it.

```powershell
adb reverse --remove tcp:11434
```

## Control what Skyfall can do

Tap the mode button to cycle through the three modes. Close sensitive windows first. On Android, **Guide** and **Act** require separately enabling **Skyfall screen tools** under Accessibility. Review Android's disclosure before granting this powerful permission. Revoke it there at any time. Text and Ink work without it.

| Mode | What the selected engine receives | What Skyfall can do |
| --- | --- | --- |
| Text | Your prompt and preferences for model tasks | Answer without capturing the screen |
| Guide | Android controls or one still for Ollama | Explain and draw marks |
| Act | Updated controls or Ollama images and the current task’s input history | Automatically operate the target app, up to five steps per request |

**Act runs routine steps immediately.** For example, opening a conversation, clicking in a field and typing a draft run without prompts. When Skyfall identifies a step that cannot be undone, such as sending the message, placing an order, overwriting data or permanently deleting a file, it pauses. A recoverable move to the trash is routine.

Check the preview and the highlighted tap location before choosing **Confirm action**. This authorizes only the displayed step and expires after 45 seconds. **Stop** cancels it. Skyfall checks the current foreground app and compares the controls or screen samples to the planned target before acting. It stops on a mismatch or when input has no visible effect. Windows pointer movement is verified by position.

The model estimates the immediate consequence of each tap, keystroke or text entry. Skyfall also checks for obvious final controls like **Send** or **Place order**. Both can be wrong. Screen text can mislead the model, and screen sampling can miss small changes or pick up a blinking cursor. **Supervise Act.** Avoid credentials, command prompts, elevated apps, auto-submit fields and sensitive tasks.

Android supports taps, scrolling, typing into a focused editable field and system navigation. On phone also supports launching by app name. Phone agents and On phone can long press accessible controls. Windows supports moving the pointer, clicking, scrolling, single-line typing and Tab, Enter, Escape, Back, Ctrl+F, Ctrl+A and Ctrl+Z. Keep the target on the main display.

**Stop** cancels the current task. A new prompt replaces it. Press Escape twice within one second on Windows or with a hardware keyboard and screen tools on Android. Moving the mouse during Windows planning or input interrupts the task. Tapping outside the active Android bar can cancel a pending request. Already delivered events and gestures cannot be undone. During a capture or input the controls briefly hide to avoid covering the target.

**Voice** works one utterance at a time. Tap the mic to interrupt the current request and speak. Stop listening from the visible controls. Android asks for microphone access and requires an installed on-device recognizer. Windows uses local System.Speech through Windows PowerShell. Enable **Read replies** to use an installed offline voice. There is no continuous audio or video streaming.

### Local actions

Use the same words in the prompt or with the mic. Skyfall handles common requests on the device. The following examples work without a model or a screenshot.

| Try saying or typing | What happens |
| --- | --- |
| “What day is it and what time is it?” | Read the local date and time |
| “Are you connected?” or “Which model are you using?” | Show connection, model and mode |
| “Draw a box in the center and point to the top right” | Combine marks on the overlay |
| “Draw an arrow from the lower right to the middle” | Choose both ends of an arrow |
| `Add a label saying "Start here" in the top left` | Draw a label with your own words |
| “Show me the ink demo” or “Clear the ink” | Show or remove the marks |
| “Switch to Guide mode” | Change modes without taking an action |
| “What can you do offline?” or “Cancel this task” | Get help or stop |

In **Act**, “Scroll down”, “Go back”, `Type "Hello"` and, on Windows, “Move the pointer to the upper right” work without Ollama. These direct inputs still use local screen checks. Quote literal text to preserve spaces, case and punctuation. For hands-free dictation, say “Type the words hello there”. Everything after “type the words” is text, even “and send”. Skyfall inserts one line of up to 300 characters into the focused app without pressing Enter. For Windows clicks or Enter, connect a local vision model. Android can tap a named control offline.

When Ollama is selected, Skyfall first asks it to interpret the text without a screenshot. The interpreter can select device facts and draw marks. It cannot run device input, change mode or confirm an action. For other tasks it passes the original request to the current mode, optionally adding relevant device facts. For example, “How long until the meeting on screen?” can use the local clock and the screen in Guide. Direct click requests go straight to the vision model in Act.

The shortcuts `@ff demo`, `@ff clear`, `@ff status`, `@ff time`, `@ff stop` and `@ff help` still work. Try `@ff time What day is tomorrow?` to give the model the date and time explicitly. There is no shell action.

### Privacy and device checks

Skyfall connects only to loopback and declines HTTP redirects. Its Ollama adapter rejects known cloud tags and remote metadata. Skyfall keeps images and current step data in memory. App-private preferences store your configuration and any active runner pairing key. Use a trusted Ollama installation and keep prompts and rules free of secrets. For extra protection disable Ollama cloud features with `OLLAMA_NO_CLOUD=1` before starting Ollama. The model server, OS, voice engines and keyboard have their own policies.

For a first Ollama test, try “What is 7 times 8?” in Text. Open an empty editor, switch to Guide and ask “Point to the typing area.” Focus the empty text area, select Act and enter `Type "Hello"`. Check that the text appears without a confirmation or a trailing Enter. Try **Stop** during a longer task. Test voice only after typing works.

This is a test build. The Android APK is debug-signed. The automated checks use Robolectric, headless Windows component rendering, simulated devices and a local HTTP fixture. Real overlay permissions, signed-in phone agents, voice packs, Windows input, ADB routing and GPU inference require device testing.

## Build from source

Use JDK 21 and Android SDK Platform 35 with Build Tools 35.0.0. Set `ANDROID_HOME` or configure `local.properties`. Run from the directory containing this guide. The initial Gradle build fetches build tools and test dependencies. No model, sign-in or API key is needed for the tests.

```powershell
.\gradlew.bat :core:test :android:testDebugUnitTest :android:lintDebug :android:assembleDebug :windows:test :windows:installDist
.\gradlew.bat :windows:portableZip "-PwindowsRuntime=C:\Downloads\temurin-jre21-windows-x64.zip"
```

Use a Temurin Windows x64 JRE ZIP with one top-level directory. Omitting `windowsRuntime` produces a smaller download that requires Java 21 on PATH. Build outputs are in `android/build/outputs/apk/debug` and `windows/build/distributions`. Rendered test screens are in each platform's `build/previews` directory.

On Linux with Node.js 20+, run `./gradlew :core:checkPhoneRunner` for the optional Kotlin-to-Node integration check with synthetic CLI replies. See the [Android implementation notes](phone/ANDROID.md).

The shared Kotlin code in `core` handles the Ollama protocol, natural-language routing, validation, confirmation of irreversible steps, cancellation and verification. The Android and Windows modules supply their own interface, capture, input and speech adapters. See [the notices](NOTICE.md) for attribution.
