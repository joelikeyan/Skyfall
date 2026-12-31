# Skyfall for Windows 0.8.0

![Skyfall's active computer control preview](docs/Glow.png)

## Build on Windows

Use an x64 Windows PC with .NET Framework 4.8, WPF and System.Speech. In PowerShell, from `skyfall/windows-native`, run `.\Build.ps1` and open `.\Skyfall.exe`. This project builds independently of Android and the original Gradle desktop app in `../windows`. Keep the embedded license intact.

For local validation, build with `.\Build.ps1 -Tests -Name SkyfallQA` and run `Start-Process .\SkyfallQA.exe -ArgumentList --policy -Wait` from this directory. See `policy-check.txt`. The policy tests use synthetic data. The `--fast` and `--plan` checks require your local Ollama vision model and use generated test screens. Ordinary builds omit these test entry points. [Test notes and limitations](TESTING.md)

## Use Skyfall

**Computer opens in Auto mode.** Tap **Talk**, speak one request, then pause. You can also type a goal and press Enter. Try “Open the calculator.” Use the green **Auto** button at the top to switch to **Review** if you want to check each step. The app remembers that choice. Each completed run reports the elapsed time, action count and number of reviews.

This x64 desktop build uses your PC’s Ollama server, a local vision model and Windows mouse and keyboard input. Skyfall reads the selected window again after acting. For a recognized Windows Calculator it can use the native display value and control labels without sending an image to Qwen for each button.

## Start

1. Open **Skyfall.exe** on an unlocked Windows desktop. The local build is unsigned. It runs without an installer, WSA or a phone.
2. Start Ollama at `http://127.0.0.1:11434` and select an installed vision model using the top model menu. The test configuration uses a custom local Qwen3 VL alias, `skyfall-qwen3vl-iq4:latest`. Your model may have another name. Ollama, the model weights and optional OpenCode are separate installations. Wait for **Local Ollama online**.
3. **Computer** opens first. Choose an ordinary, restored window you are comfortable sharing with your local model, or name the app in your request. You can also use **Open an app**. The launcher offers Notepad, Calculator, Paint and File Explorer when their Windows launchers are installed. Other eligible apps can be selected once open.
4. Try a blank Notepad document. Choose its window, check the preview and ask “Put the words Blue lake in this empty note, then tell me what you see. Leave it unsaved.” Speak using **Talk** or type your own goal. Enter sends a message. Shift + Enter adds a line.
5. When prompted, check the window, action, text and yellow pointer marker. Click the preview to enlarge it. **Allow window** permits local inspection and routine steps for that window during the task. **Approve step** applies the specific action. **Cancel** declines. Keep the computer unlocked and leave the pointer and keyboard alone during a step.

**Stop** cancels a running request. Use **Ctrl + Alt + S** from any app, or **Ctrl + Alt + Shift + S** if that backup is shown in the footer. If neither can be registered, Skyfall uses Review. **Esc** works inside Skyfall. Stop cannot reverse previous actions. Check the target before repeating a stopped task.

## Take control of a window

With Skyfall open in **Computer**, switch to the app you want to use. Press **Ctrl + Alt + Space** if the shortcut is shown in the Skyfall footer. Skyfall brings up a local preview of that window and preserves your draft. Check the preview, then speak or type your request. You can also use **Choose window**. Sending your request shares the selected preview with your local model.

- **Blue and violet** around the monitor mean a computer task is running. A small caption shows what Skyfall is doing and how to stop it. The indicator passes clicks through to the app underneath. It follows the display containing the active target.
- **Amber** means input is paused. Move your mouse freely to review the proposed action. Declining ends the run.
- **Take over** by moving the pointer more than 12 pixels while the blue indicator is active, or use the stop shortcut printed at the top. Changing foreground apps during planning stops the run. Ordinary keyboard use alone is not a dependable stop signal. Wait for the indicator to clear before continuing. Input already delivered cannot be undone by Stop.
- **No border** means Skyfall is not running a Computer task. Plain previews, microphone input, Chat and Code do not start desktop control. The app does not monitor mouse displacement outside a task.

## How much control it has

- Skyfall can switch among eligible apps, click, double-click, right-click, move or drag the pointer, scroll, enter a single line of text in an editable field and press supported navigation and editing shortcuts. The model can combine those operations over multiple steps. There is no phrase list to memorize.
- For a transfer between apps, check the short value shown when switching windows. If the source value or destination is wrong, cancel. Supported single-line Windows text boxes can offer **Replace the entire focused field**. Skyfall checks the old field value locally before writing and reads back the new one. This affects the entire field, even if only part of it was selected. Other editors may require manual selection and review.
- A changed preview causes a fresh review before Skyfall retries a proposed input. If a real app takes focus unexpectedly, check the active window before continuing.
- The active task uses one selected window at a time. It reads snapshots between steps. It does not record live video or continuously watch every monitor. It can propose a switch and may ask you to select a new dialog manually. It compares the expected window and controls to the current state before input. A visible change alone cannot establish whether the task succeeded.
- **Auto** can use navigation keys, scroll, select named tabs and edit fields, click recognized navigation controls and perform basic calculations. A direct request naming Calculator can open it without review. Many other apps require a window approval. Selecting a window yourself also grants scope for the task.
- In eligible empty local fields such as Notes, Auto can enter a short literal from your request or a value approved during a window switch. Existing text replacement, submissions, saving, unlabelled locations and unknown actions require review. Classification depends on Windows control information. Supervise the run and keep sensitive content closed. A familiar label alone cannot guarantee an action is harmless.
- A run stops after 24 steps, 9 minutes, a 90-second review timeout, or repeated identical proposals. The current response and preview remain available for follow-up. Unresponsive windows, stale images, focus changes or blocked input can pause a task.
- If several app windows match, select the intended one yourself. The planner sees process names and window numbers for the unselected apps. A scroll inside a particular pane can be proposed for review. Check the marker before accepting.
- Some custom canvases, pop-ups, browser pages, protected apps, elevated apps, mixed-DPI displays and minimized windows may be unreliable. If necessary restore the target, select it again, and refresh the preview. The model can misread labels or coordinates. Decline anything unexpected.
- Leave sign-in, passwords, security prompts, banking and payment actions to the person at the computer. The app excludes common sensitive window titles, terminals and some system tools and checks for exposed password fields. These checks cannot catch every sensitive screen. Close or hide private information before selecting a window.

## Voice, Chat and Code

**Talk** uses the installed Windows speech recognizer. With Computer in front and an empty composer, a clear spoken goal starts automatically after you pause. Low-confidence speech and additions to an existing draft stay in the composer. To check every transcript, turn off **Preferences → Send spoken computer goals after a pause**. Skyfall listens for one request per tap in Computer. **Read replies aloud** uses the Windows voice. **Conversation mode** is for Chat. Recognition needs a working microphone, speech language and existing microphone permission.

**Chat** streams responses from the selected local model and accepts a still image. It has no mouse or keyboard tools.

**Code** works on one source file at a time. Open a file, paste an excerpt, or start with an empty editor. Ask for a change, review the returned code, choose **Use code**, then **Save as…**. The backend button switches between direct local generation and a detected installation of OpenCode using the same Ollama model. This build configures OpenCode with tools denied. It cannot automatically run commands, test a project, or modify other files. OpenCode is optional. No provider sign-in is needed for this configuration. The editor supports up to 14,500 characters per request. Keep secrets out of the editor.

## Local data and limits

Only the selected local model is used for each request. The agent can provide running app names, the chosen window image, title, visible control labels, recent conversation and step descriptions to Ollama. Ordinary chat history and screenshots stay in Skyfall’s memory for this session. Preferences and startup errors are stored under `%LOCALAPPDATA%\SkyfallWindows`. OpenCode uses a separate local data directory inside it and may keep requests and source content. Interacting with another app can cause that app to use its normal online services. Review inputs before anything is sent or saved.

Auto can warm the installed default Qwen model on launch to reduce first-request latency. This uses local memory. Timing depends on your hardware, model load and other apps.

## Android compatibility

The separate Android workspace and this Windows project both target `skyfall-qwen3vl-iq4:latest`. Windows uses Ollama on loopback. Android retains its own WSA host address and OpenCode provider configuration. A physical phone needs its own reachable endpoint. This release does not expose a new service, sync histories or grant either device control of the other.

Select and copy a request as ordinary text, then paste it into a draft on the other platform using your preferred transfer method. Check the destination and choose a local target before sending. Window handles, screenshots, automation steps and approvals stay on their originating platform. There is no automatic clipboard bridge.

The Windows source builds independently with `Build.ps1`. The optional `CheckCompatibility.ps1 -AndroidProject <path-to-android-directory>` checks the two local source trees without building Android or contacting a device. The source bundle includes the Skyfall project license.
