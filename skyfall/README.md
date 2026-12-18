# Skyfall 0.1.0

**Skyfall is Joe’s local AI assistant for Android and Windows.** It puts a movable prompt and click-through ink over your apps. It can work offline for drawing, use Ollama for questions, or propose one input at a time for approval. No account is required.

Skydive is OpenAI’s computer-use interface. [Freefall](https://github.com/colonelpanic8/freefall) is an unofficial open-source client for Skydive. Skyfall is Joe’s version, with the model and controls running on your own hardware.

## Try ink on a Pixel first

1. Install the **Skyfall Android test APK** on Android 12 or newer. The app ID is `io.github.joelikeyan.skyfall`. It installs separately from Freefall and Offline Android Agent.
2. Open Skyfall and tap **Tap here** through the yellow ink. A counter confirms that the underlying control received the tap. This screen works without permissions.
3. Choose **Enable floating bar**, select Skyfall in Android settings, and allow display over other apps. Return to Skyfall. Use **Start floating bar** if needed. Allow notifications if you want a Close action in the notification shade.
4. Open a harmless app. Tap **Ink** to draw an arrow, box, underline and label. Tap Ink again to clear. Drag the mint logo to move the bar. Tap it to collapse or expand. Use **×** to close it.

Android may hide overlays on secure screens. Turning the display off ends the overlay session.

## Try ink on Windows

Extract the entire Windows x64 ZIP. Open **Skyfall.cmd** in the extracted Skyfall folder. The bundled build includes a Java runtime. Try **Ink** over an empty Notepad window on the primary display. Drag or tap the logo as on Android.

## Connect the local model

Use a recent version of [Ollama for Windows](https://ollama.com/download/windows) with structured outputs and a local vision model. The default is Gemma 3 12B. Download the weights once on the laptop.

```powershell
ollama pull gemma3:12b
ollama list
```

Keep Ollama running on `127.0.0.1:11434`. The Windows bar can connect directly. To choose another installed model, open **Settings** or **⚙**, enter its exact tag and save. Text-only models support Text mode. Inference speed and GPU use depend on your hardware and Ollama configuration. Check `ollama ps` while a request runs.

For the Pixel, install [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) on Windows, turn on USB debugging, connect a data cable, and trust only your own laptop. From a terminal with adb on PATH and one authorized device attached, run the following.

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

| Mode | What goes to the local model | What Skyfall can do |
| --- | --- | --- |
| Text | Your prompt and preferences | Answer without capturing the screen |
| Guide | Also one still of the main display per request | Explain and draw marks |
| Act | A still for planning, followed by verification images and the approved action history | Propose one action at a time, up to five per request |

Act shows a preview of the input and points to tap or scroll coordinates. Move the bar if it covers the target. Check the actual target, text and consequences before choosing **Approve one step**, especially for a send, delete or purchase. All inputs require approval, even when the model describes them as harmless. Approvals expire after 45 seconds. Skyfall compares the foreground window and sampled pixels again before input. It stops on a mismatch or no visible change after input. These checks can miss a small change or reject a blinking cursor. They cannot prove the task succeeded.

Android supports taps, swipes for scrolling, insertion in a focused editable field and Back. Windows supports clicks, scrolling, single-line typing and a limited set of shortcuts (Tab, Enter, Escape, Back, Ctrl+F, Ctrl+A, Ctrl+Z). Do not use Act with credentials, command prompts, elevated apps or sensitive tasks. Screen text can mislead a model. Keep the target on the main display.

**Stop** cancels the current task. A new prompt replaces it. Press Escape twice within one second on Windows or with a hardware keyboard and screen tools on Android. Moving the mouse during Windows input interrupts further input. Tapping outside the active Android bar can cancel a pending request. Already delivered events and gestures cannot be undone. During a capture or input the controls briefly hide to avoid covering the target.

**Voice** works one utterance at a time. Tap the mic to interrupt the current request and speak. Stop listening from the visible controls. Android asks for microphone access and requires an installed on-device recognizer. Windows uses local System.Speech through Windows PowerShell. Enable **Read replies** to use an installed offline voice. There is no continuous audio or video streaming.

### Local actions

| Prompt | Result |
| --- | --- |
| `@ff demo` | Draw the sample ink offline |
| `@ff clear` | Clear the marks |
| `@ff status` | Show connection and mode |
| `@ff time` | Show local date and time |
| `@ff time What day is tomorrow?` | Add the clock result to this request in the current mode |
| `@ff stop` | Cancel the task |
| `@ff help` | List commands |

Only exact named operations are available. The model cannot invoke a shell. Local actions do not start a model request unless you add a follow-up to `@ff time`.

### Privacy and device checks

Skyfall talks to loopback, declines HTTP redirects and rejects model tags or metadata indicating cloud hosting. It keeps screen images and the current task in memory. Only preferences such as the model tag, instructions, pace and voice setting persist. Use a trusted Ollama installation and keep prompts and rules free of secrets. For extra protection disable Ollama cloud features with `OLLAMA_NO_CLOUD=1` before starting Ollama. The model server, OS, voice engines and keyboard have their own policies.

For a first test, try “What is 7 times 8?” in Text. Open an empty editor, switch to Guide and ask “Point to the typing area.” In Act, ask “Type hello in the focused empty editor.” Press **Stop** when the preview appears and confirm nothing changed. Repeat and approve once. Check the result yourself. Test voice only after typing works.

This is a test build. The Android APK is debug-signed. The automated checks use Robolectric, headless Windows component rendering, simulated devices and a local HTTP fixture. Real overlay permissions, voice packs, Windows input, ADB routing and GPU inference require device testing.

## Build from source

Use JDK 21 and Android SDK Platform 35 with Build Tools 35.0.0. Set `ANDROID_HOME` or configure `local.properties`. Run from the directory containing this guide. The initial Gradle build fetches build tools and test dependencies. No model, sign-in or API key is needed for the tests.

```powershell
.\gradlew.bat :core:test :android:testDebugUnitTest :android:lintDebug :android:assembleDebug :windows:test :windows:installDist
.\gradlew.bat :windows:portableZip "-PwindowsRuntime=C:\Downloads\temurin-jre21-windows-x64.zip"
```

Use a Temurin Windows x64 JRE ZIP with one top-level directory. Omitting `windowsRuntime` produces a smaller download that requires Java 21 on PATH. Build outputs are in `android/build/outputs/apk/debug` and `windows/build/distributions`. Rendered test screens are in each platform's `build/previews` directory.

The shared Kotlin code in `core` handles the Ollama protocol, validation, approval, cancellation and verification loop. The Android and Windows modules supply their own interface, capture, input and speech adapters. Skyfall builds independently of the parent Freefall client. See [the notices](NOTICE.md) for attribution.
