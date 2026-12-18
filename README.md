# Skyfall

[![Skyfall over a moonlit lake during a meteor shower](skyfall/brand/skyfall.png)](https://github.com/joelikeyan/Skyfall)

**A local AI assistant for Android and Windows by [Joe (@joelikeyan)](https://github.com/joelikeyan).** Ask about the screen, draw over any app, or approve a click or keystroke. Skyfall runs its model through Ollama on your own hardware.

[Android setup](skyfall/README.md#try-ink-on-a-pixel-first) · [Windows setup](skyfall/README.md#try-ink-on-windows) · [Connect Ollama](skyfall/README.md#connect-the-local-model) · [Build from source](skyfall/README.md#build-from-source)

## Try the ink offline

| Android | Windows |
| --- | --- |
| <img width="415" alt="Skyfall floating bar on Android with offline ink enabled" src="skyfall/brand/android-bar.png"> | <img width="415" alt="Skyfall floating bar on Windows in offline mode" src="skyfall/brand/windows-bar.png"> |
| Tap the practice button through the yellow ink. Enable the floating bar to try it in another app. | Open **Skyfall.cmd**, then select **Ink** over an empty Notepad window. |

Drag the shooting star to move the bar. Tap it to fold or expand it. Offline ink works without a model, an account or screen capture.

## Choose what to share

- **Text** sends your question and preferences to your local model.
- **Guide** adds one screenshot so Skyfall can point out a control or explain what you see.
- **Act** previews each proposed input for your approval and checks the screen before and after it runs.

Use **Stop** to cancel a task. The [setup guide](skyfall/README.md) covers permissions, local voice, keyboard shortcuts and connecting a Pixel to your laptop over USB.

## Project files

[Android app](skyfall/android/) · [Windows app](skyfall/windows/) · [Shared Kotlin code](skyfall/core/) · [Logo and icons](skyfall/brand/) · [MIT license](LICENSE) · [Third-party notices](skyfall/NOTICE.md)
