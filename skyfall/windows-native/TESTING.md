# Windows 0.9.0 verification

Local trials used an unlocked x64 Windows desktop with one display, `skyfall-qwen3vl-iq4:latest` in loopback Ollama and a locally installed OpenCode. The test images in [docs](docs/) are renders of generated data. The desktop trials used test builds of the same control loop with a restricted window list. The distributable omits the test harness.

## Observed behavior

| Check | Result |
| --- | --- |
| Bar and workspace | 59 checks passed. They cover switching views, compact state, window release, voice thresholds, draft handling, preview boundaries, Guide marks and diff handling. |
| Input and review rules | 53 checks passed on synthetic controls, including stale frames, ambiguous destinations, text verification, pointer displacement and edge placement. |
| Calculator to a disposable form | The app operated Windows Calculator to multiply 6 by 7 and entered **42** in the other window’s blank Notes field. Eight actions, one destination review. One run took 46.3 s including 20 s in review. |
| One-page control | The app clicked Next, read OCEAN 26 and stopped before Finish. No review. A run took 17.5 s. |
| Fast and detailed planning | Both synthetic runs opened the right mock target, finished a full workflow at COMPLETE 58, stopped a one-page task at OCEAN 26 and proposed Blue lake in the empty text field. |
| Stop | Pointer takeover and the registered backup shortcut each closed all four monitor edges during separate input-free control checks. |
| Guide and Live | Ctrl + Alt + Space preserved the question. Guide read LAKE 74 and marked Next. The test page stayed unchanged until a manual click passed through the outline. The preview refreshed after the click and paused when minimized. |
| Watch | On a live disposable form, the first check reported LAKE 74. A manual page change caused Watch to report OCEAN 26 and return to Guide. No input came from Watch. |
| Local conversation | A short arithmetic answer streamed in 0.42 s on one warm trial. Two generated voice turns led to “four”, then “five” using the previous answer. Both replies produced synthesized audio in memory. |
| Speech | Windows wake grammar recognized the two generated wake and stop phrases and rejected an unrelated sample. The packaged English recognizer returned 14 of 15 exact generated transcripts. It heard “and one to that number” for “Add one to that number.” This scored 0.72 and stayed below both auto-send thresholds. The exact-match benchmark reports one mismatch. |
| Audio input | A separate two-second default input check delivered 16 kHz mono audio, peak 18/100 on the app’s meter. Audio was discarded without transcription. No real speaker recognition or acoustic playback quality was verified. |
| Code | Both Direct and OpenCode used a named constant in a second Python file and proposed a correct edit to the active file. The source buffers stayed unchanged. Direct took 1.47 s and 11.41 s in two trials, OpenCode 22.46 s and 19.83 s. Declining a live proposal left the editor blank. Generated code was never executed. |

![Review pauses task input](docs/GlowReview.png)

## Reproduction

From the Windows source folder, use `.\Build.ps1 -Tests -Name SkyfallQA`. Add `-SpeechDirectory $voice` as described in [setup](README.md) for the packaged voice checks. Run a flag with `Start-Process .\SkyfallQA.exe -ArgumentList '--bar-tests' -Wait -PassThru`. Check the exit code and text output in the working directory.

| Flag | Purpose |
| --- | --- |
| `--bar-tests`, `--policy` | Synthetic state and input checks. |
| `--check`, `--layout` | Load the UI, check local model availability and optionally render the fixtures. Only `--check` is also in the ordinary build. |
| `--fast`, `--plan`, `--guide`, `--watch` | Local vision checks against generated screens. No desktop control. |
| `--wake`, `--local-speech` | Generated audio. Local speech returns the count of mismatches, or a setup error. Voice, version and hardware can change the result. |
| `--meter-only` | Opens the default microphone for a two-second level test only. |
| `--services`, `--code-tests` | Synthetic prompts, offline dictation and local Ollama. Services exercises OpenCode, which must already be installed. The code test reports a skip when OpenCode is absent. |

For supervised tests build with `-Tests -Name SkyfallControlLab`, `SkyfallPageLab`, `SkyfallGuideLab`, `SkyfallWatchLab`, `SkyfallStopLab` or `SkyfallVoiceLab`. Launch just one at a time. For control, start with Calculator closed and use only the disposable form. For Page, Guide and Watch, select the test form with Ctrl + Alt + Space before sending the draft. In Watch, advance the page yourself. StopLab waits for interruption without sending input. VoiceLab routes two synthetic turns through Chat and in-memory speech synthesis when Talk is clicked.

## Limits

These results are individual observations. They do not establish parity with hosted real-time assistants, exact transcription of human speech, continuous video understanding, arbitrary app compatibility, unattended automation or physical multi-monitor operation. Android has separate [verification notes](../../ANDROID-0.6.md).
