# Skyfall

[![Skyfall over a moonlit lake during a meteor shower](skyfall/brand/skyfall.png)](https://github.com/joelikeyan/Skyfall)

**A local AI assistant for Android and Windows by [Joe (@joelikeyan)](https://github.com/joelikeyan).** Type or speak a request to draw over an app, explain the screen or get work done. Skyfall runs its model through Ollama on your own hardware.

[Android setup](skyfall/README.md#try-ink-on-a-pixel-first) · [Windows setup](skyfall/README.md#try-ink-on-windows) · [Connect Ollama](skyfall/README.md#connect-the-local-model) · [Build from source](skyfall/README.md#build-from-source)

## Try the ink offline

| Android | Windows |
| --- | --- |
| <img width="415" alt="Skyfall floating bar on Android with offline ink enabled" src="skyfall/brand/android-bar.png"> | <img width="415" alt="Skyfall floating bar on Windows in offline mode" src="skyfall/brand/windows-bar.png"> |
| Tap the practice button through the yellow ink. Enable the floating bar to try it in another app. | Open **Skyfall.cmd**, then select **Ink** over an empty Notepad window. |

Drag the shooting star to move the bar. Tap it to fold or expand it. Offline ink works without a model, an account or screen capture.

## Ask in your own words

Try **“Draw a box in the middle and point to the top right”** or **“What day is it and what time is it?”** Both work offline. Connect to local Ollama for more flexible phrasing and requests about what's on screen. See [local actions](skyfall/README.md#local-actions) for examples.

## Choose what to share

- **Text** sends your question and preferences to your local model.
- **Guide** adds one screenshot so Skyfall can point out a control or explain what you see.
- **Act** automatically moves the Windows pointer, clicks or taps, types and scrolls. Skyfall asks for confirmation when it identifies an irreversible action, such as sending a message, placing an order or permanently deleting a file.

For example, Skyfall can open a composer and type a draft without interruption. It should pause at **Send**. Detection can miss consequences, so keep an eye on the target app.

Use **Stop** to cancel a task. The [setup guide](skyfall/README.md) covers permissions, local voice, keyboard shortcuts and connecting a Pixel to your laptop over USB.

## Project files

[Android app](skyfall/android/) · [Windows app](skyfall/windows/) · [Shared Kotlin code](skyfall/core/) · [Logo and icons](skyfall/brand/) · [MIT license](LICENSE) · [Third-party notices](skyfall/NOTICE.md)
