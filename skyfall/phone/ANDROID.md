# How Skyfall controls Android

[Phone setup](../README.md#control-android-offline) · [Signed-in agent setup](../README.md#use-a-signed-in-phone-agent)

## Architecture

The default On phone engine uses Android accessibility controls and deterministic commands. For signed-in accounts, the optional terminal integration follows the CLI approach described in [Buddy’s guide](https://github.com/ghorbelhamdi/buddy-android/blob/main/docs/GUIDE.md#how-it-works). Skyfall sends one outbound request per plan. It owns validation and screen interaction. An agent gets numbered labels through the runner and has no direct phone-control API in Skyfall.

## One request from start to finish

1. The existing floating bar submits typed and spoken requests to the same session. A replacement request cancels pending work. Text mode never observes a screen.
2. For On phone and CLI screen tasks, Android hides the overlay. `PhoneScreen` visits at most 512 nodes and records up to 96 labeled controls. It associates text with clickable parents, clips rectangles to the display and records capabilities. A visible password node stops inspection. Editable values contribute only a local change indicator. The external planner gets field hints and focus state.
3. On phone matches English commands. A paired CLI instead receives the request, preferences, step history and the numbered labels for that task. Ollama keeps the original screenshot workflow. Skyfall never silently switches providers when one is unavailable.
4. The agent can answer, point or propose one action. Skyfall validates the action type, current ID, capability, input length and mode. It takes the target label and position from Android. A CLI cannot submit raw tap coordinates, grant its own confirmation, or supply a shell command to Skyfall. The local app launcher accepts one exact exported launcher label.
5. A recognized irreversible effect pauses for one confirmation. Skyfall checks the foreground window and the current controls again, performs the action, and observes the change. The checked node references are discarded when the bar returns. Unchanged or stale screens stop the loop. A request can issue up to five inputs.

A screen can contain private content or misleading directions. Apps can omit labels, reuse views, change while a gesture is in flight, or report effects imprecisely. Confirmation is a best-effort precaution. Use a harmless app for initial tests.

## Phone runner boundary

The script uses Node’s standard library. It listens only on IPv4 loopback port 31947. A fresh random pairing key authenticates and encrypts local messages with AES-GCM. Responses are bound to the request. The runner rejects repeats and expired requests. Skyfall saves the key in app-private preferences until replaced or cleared. Keep it private. Restarting the runner invalidates the old pairing.

Each task invokes a fixed CLI executable with separate arguments in a fresh temporary directory. The runner does not evaluate command text from the phone. It bounds output, rejects concurrent plans, and stops a running child on timeout or connection close. CLI configuration, extensions, tool access, account storage, billing and provider retention remain under that CLI’s control. Use an isolated account profile without additional tools. A local pairing key protects only the connection between the app and the terminal.

## Verification

The core tests simulate multi-step requests, changed targets, ambiguous labels, unsupported controls and irreversible actions. Android tests exercise the bar, settings, field redaction and password rejection with Robolectric. The optional `:core:checkPhoneRunner` test starts the real Node runner code on an ephemeral loopback port and limits its executable search path to four generated fixture programs. It checks pairing and a validated tap for each CLI. The release check also parsed Buddy’s packaged sample replies from Codex 0.162.1, OpenCode 2.0.29, Antigravity 1.4.7 and Grok 1.0.70. These tests do not establish that current provider accounts, CLI versions, permission dialogs or device gestures work on a specific phone.
