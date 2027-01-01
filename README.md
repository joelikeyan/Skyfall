# Skyfall

[![Skyfall over a moonlit lake during a meteor shower](skyfall/windows-native/meteor_shower.png)](skyfall/windows-native/)

Skyfall is a local assistant for Windows and Android. The two apps build independently and can use the same Ollama model. They exchange plain text drafts when you choose to share them. Screens, chat histories and approvals stay with each app.

## [Windows 0.9.5](skyfall/windows-native/README.md)

![Skyfall floating bar](skyfall/windows-native/docs/Bar.png)

Speak or type a task in **Computer**. **Auto** can open a supported app you name, navigate and check the result. **Ctrl + Alt + Space** selects the foreground window. When the border turns amber, move freely to review. Click the approval button or press **Ctrl + Enter** in Skyfall. Use the displayed stop shortcut at any time.

Try “Install Halo Infinite” to open an existing Windows installation, or “Go to the Xbox app and install Halo Infinite” to use Xbox. In Auto, Skyfall opens an already playable game or requests installation for the exact verified free or owned title. “Find Halo Infinite in Xbox” stops at the listing. The border shows the current step. See [Xbox game searches](skyfall/windows-native/README.md#xbox-game-searches).

- **Guide** answers questions about a selected window and can point to a visible control. **Watch** waits for a specific visible change without sending input.
- **Chat → Talk live** starts a local conversation. Replies can start playing while Qwen is writing. Tap the mic to interrupt with a follow-up. **End talk** or Esc ends the session.
- **Fast** can use one model plan for short page moves, named blank fields and simple Calculator tasks. It can put a verified calculation into an explicitly named empty local field. Other transfers, overwrites and consequential clicks still need review.
- **Code** proposes edits to one file using up to five related files, with direct Ollama or local OpenCode.
- Expand **Workspace** for the editor and conversation list. Return with **Floating bar**. The compact bar, context, settings, planner and log share one session.

From `skyfall/windows-native`, build with `.\Build.ps1` and start `.\Skyfall.exe`. The [setup guide](skyfall/windows-native/README.md) covers local Qwen, the optional English voice pack and stop controls. See [verification](skyfall/windows-native/TESTING.md) for measured behavior and limits.

## [Android 0.6.2 preview](ANDROID-0.6.md)

Start **Local chat · Ollama** from Chats to ask questions before installing any coding tools. The separate Buddy-derived workspace offers coding agents and Android tools. Direct chat uses a reachable local model server. It has no phone control or shell tools. The Windows app runs independently of WSA, Android, USB and ADB.

The native Windows project is in `skyfall/windows-native/`. The Android and shared Kotlin projects are in `skyfall/android/` and `skyfall/core/`. The earlier Kotlin desktop project is preserved in `skyfall/windows/`.

<details>
<summary>Earlier 0.4.0 tools and instructions</summary>

The guide below describes the original ink interface. Use the setup links above for the current projects.

**A local AI assistant for Android and Windows by [Joe (@joelikeyan)](https://github.com/joelikeyan).** Type or speak a request to draw over an app, explain the screen or get work done. Android can work entirely on the phone. Both platforms support local Ollama.

[Android setup](skyfall/README.md#try-ink-on-a-pixel-first) · [Windows setup](skyfall/README.md#try-ink-on-windows) · [Connect Ollama](skyfall/README.md#connect-the-local-model) · [Build from source](skyfall/README.md#build-from-source)

## Use your phone without a PC

On Android, choose **On phone**, start the bar and enable **Skyfall screen tools**. Try **“Read the screen”** in Guide, then **“Open Calculator”** in Act. You can tap visible controls, long press, type, scroll or go Home without root, ADB, an account or a computer.

For open-ended tasks, choose **Codex**, **OpenCode**, **Antigravity** (Gemini) or **Grok**. The ARM64 APK includes Linux. Tap **Install**, then **Sign in** inside Skyfall and approve access in your browser. Each CLI uses your own provider account. No companion app or terminal is required. The provider can receive prompts and visible screen text. [Set up a phone agent](skyfall/README.md#use-a-signed-in-phone-agent) · [Android design and findings](skyfall/phone/ANDROID.md)

## Try the ink offline

| Android | Windows |
| --- | --- |
| <img width="415" alt="Skyfall floating bar on Android with offline ink enabled" src="skyfall/brand/android-bar.png"> | <img width="415" alt="Skyfall floating bar on Windows in offline mode" src="skyfall/brand/windows-bar.png"> |
| Tap the practice button through the yellow ink. Enable the floating bar to try it in another app. | Open **Skyfall.cmd**, then select **Ink** over an empty Notepad window. |

Drag the shooting star to move the bar. Tap it to fold or expand it. Offline ink works without a model, an account or screen capture.

## Ask in your own words

Try **“Draw a box in the middle and point to the top right”** or **“What day is it and what time is it?”** Both work offline. Choose an agent or Ollama for more flexible phrasing. See [local actions](skyfall/README.md#local-actions) for examples.

## Choose what to share

- **Text** handles local requests or sends your question and instructions to the selected model without reading your screen.
- **Guide** reads visible Android controls, or a screenshot for Ollama, to explain the screen and point things out.
- **Act** automatically moves the Windows pointer, clicks or taps, types and scrolls. Skyfall asks for confirmation when it identifies an irreversible action, such as sending a message, placing an order or permanently deleting a file.

For example, Skyfall can open a composer and type a draft without interruption. It should pause at **Send**. Detection can miss consequences, so keep an eye on the target app.

Use **Stop** to cancel a task. The [setup guide](skyfall/README.md) covers permissions, local voice, keyboard shortcuts and connecting a Pixel to your laptop over USB.

## Project files

[Android app](skyfall/android/) · [Windows app](skyfall/windows/) · [Shared Kotlin code](skyfall/core/) · [Logo and icons](skyfall/brand/) · [MIT license](LICENSE) · [Third-party notices](skyfall/NOTICE.md)

</details>
