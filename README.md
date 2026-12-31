# Skyfall

[![Skyfall over a moonlit lake during a meteor shower](skyfall/windows-native/meteor_shower.png)](skyfall/windows-native/)

## Current projects

**[Windows 0.8.0](skyfall/windows-native/)** is the standalone desktop assistant. Ask in plain language, by voice or text, to work in a Windows app. Skyfall reads the selected window, asks a local model for the next step, uses Windows input and checks the result. A blue and violet border shows an active task. Amber means a step needs review. Move the mouse while the border is blue or press the stop shortcut displayed on screen to take over.

Build with PowerShell from `skyfall/windows-native` using `.\Build.ps1`, then start `.\Skyfall.exe`. With Computer open, press **Ctrl + Alt + Space** in the target app to preview it. Choose a local Ollama vision model. [Windows setup](skyfall/windows-native/README.md) · [Control preview](skyfall/windows-native/docs/Glow.png) · [Verification](skyfall/windows-native/TESTING.md)

**[Android 0.6.1 preview](ANDROID-0.6.md)** opens a chat and coding workspace adapted from Buddy. It builds independently with Gradle. Windows and Android use separate controls and settings. They can use the same local Ollama model on a reachable server. Text requests can be copied between devices manually. Chats, screenshots and action approvals do not sync.

The Android source and the Windows desktop source build separately. The earlier Kotlin desktop module remains in `skyfall/windows`.

## Earlier 0.4.0 tools and instructions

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
