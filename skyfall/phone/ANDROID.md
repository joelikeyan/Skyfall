# How Skyfall controls Android

[Phone setup](../README.md#control-android-offline) · [Signed-in agent setup](../README.md#use-a-signed-in-phone-agent)

## Architecture

The default On phone engine uses Android accessibility controls and deterministic commands. The optional account integrations follow the phone-local architecture in [Buddy’s guide](https://github.com/ghorbelhamdi/buddy-android/blob/main/docs/GUIDE.md#how-it-works). Skyfall starts each CLI directly in a private Alpine installation. The agent gets numbered labels and proposes a plan. Only Skyfall controls the Android screen.

## One request from start to finish

1. The existing floating bar submits typed and spoken requests to the same session. A replacement request cancels pending work. Text mode never observes a screen.
2. For On phone and CLI screen tasks, Android hides the overlay. `PhoneScreen` visits at most 512 nodes and records up to 96 labeled controls. It associates text with clickable parents, clips rectangles to the display and records capabilities. A visible password node stops inspection. Editable values contribute only a local change indicator. The external planner gets field hints and focus state.
3. On phone matches English commands. A signed-in CLI receives the request, preferences, step history and the numbered labels for that task. Ollama keeps the original screenshot workflow. Skyfall never silently switches providers when one is unavailable.
4. The agent can answer, point or propose one action. Skyfall validates the action type, current ID, capability, input length and mode. It takes the target label and position from Android. A CLI cannot submit raw tap coordinates, grant its own confirmation, or supply a shell command to Skyfall. The local app launcher accepts one exact exported launcher label.
5. A recognized irreversible effect pauses for one confirmation. Skyfall checks the foreground window and the current controls again, performs the action, and observes the change. The checked node references are discarded when the bar returns. Unchanged or stale screens stop the loop. A request can issue up to five inputs.

A screen can contain private content or misleading directions. Apps can omit labels, reuse views, change while a gesture is in flight, or report effects imprecisely. Confirmation is a best-effort precaution. Use a harmless app for initial tests.

## Linux and accounts

* The APK contains a source-built ARM64 PRoot executable and loader, supporting libraries and a pinned Alpine minirootfs. Android extracts the native executables on installation. Each provider gets a fresh filesystem in app-private no-backup storage. These directories share one Android UID. PRoot provides Linux compatibility and is not a security boundary against malicious code.
* **Install** checks the image digest before extraction, creates links last, configures DNS from the phone and uses Alpine’s signed package repositories. The [installer](../android/src/main/assets/linux/install-cli.sh) downloads the selected ARM64 binary from its official distribution, checks the pinned SHA-256 digest and runs no downloaded setup scripts. Codex and OpenCode come from their native npm packages. Antigravity also needs the Ubuntu glibc loader and libraries. Skyfall verifies the CLI with `--version` before moving the staging directory into place.
* A non-exported foreground service owns one setup operation at a time and stays available during browser authorization. Device sign-in uses the CLI’s own command. The Android UI displays only the code and opens a validated HTTPS link on the provider’s domain. For Google, the user returns the authorization code via a temporary field connected to the CLI’s standard input. Setup blocks Skyfall screen access. No provider passwords or one-time codes are saved in preferences. The CLI retains its session in its own directory.
* **Connect** checks saved sign-in state locally. For Grok, Skyfall checks for a nonempty local authentication file. An expired session or an account without provider access may still fail when sending a request. To switch accounts or recover from a stale sign-in, remove that agent and install it again.
* Each task uses a new working directory, fixed arguments or standard input, separate diagnostic output, a 110-second limit and bounded output. Skyfall accepts only final assistant text from the selected protocol. It ignores tool events. Provider CLI behavior, local files and account policies remain under that provider’s control.

## Verification

Offline tests cover image integrity and extraction, cancellation, process I/O, browser domain validation, simulated sign-in prompts, settings, screen redaction, validated plans and irreversible actions. The 0.4.0 build also parsed sample replies from all four providers and started the pinned Linux binaries under ARM64 userspace emulation.

On a Pixel, test each fresh installation with **Install → Sign in → Open browser → Save preferences → Connect**. Confirm that closing and reopening Skyfall preserves the sign-in, stopping a task interrupts it and removing one agent leaves the others usable. Emulation does not exercise Android’s native process restrictions, real accounts or live accessibility.
