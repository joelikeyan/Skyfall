# Windows 0.9.1 verification

Tested on one unlocked x64 Windows desktop with the local Ollama preset `skyfall-qwen3vl-iq4:latest` (Qwen3 VL 8B). The live tests used the shipping control loop with a test-only window list restricted to a disposable form and Windows Calculator. The release omits the harness. Images in [docs](docs/) are rendered fixtures.

## Timing comparison

| Task | Windows 0.9.0 | Windows 0.9.1 | Measurement |
| --- | ---: | ---: | --- |
| Four-sentence Chat reply | 1.98 s | 0.50 s | First synthesized audio samples, median of 10 per build |
| One-number Chat reply | 0.163 s | 0.153 s | Same measurement, median of 6 per build |
| One-page plan and heading | 3.81 s | 0.94 s | First action decision through final answer on two generated screens, median of 10 per build |
| Calculator to a form | 26.8 s | 10.0 s | One matched eight-action desktop run per build, review time excluded |

For the first three rows, [PerformanceTests.cs](PerformanceTests.cs) alternated a short sky description and a page request, then asked for a single number. Two blocks ran in opposite version order with the same local model preloaded. The 0.9.0 comparison used the original code plus the test entry point and original whole-answer speech timing. The 0.9.1 trials used [SpeechFlow.cs](SpeechFlow.cs) and visible static labels for the generated native form. The prompts were held constant. The generated wording varied. Median long-answer lengths were 208.5 and 211.5 characters. The measurements were taken during development, before the final follow-up entry fix.

The audio clock starts at model request and stops when Windows speech synthesis first writes a sample above a small noise threshold to a 16 kHz in-memory stream. It excludes microphone capture, recognition time, actual speaker output and most window rendering overhead. The page test excludes real input and rendering. Its synthetic labels mirror the visible headings. The visual fallback has its own separate tests. Short-answer differences are too small to draw a reliable conclusion.

For the real desktop test, both runs started with Calculator closed. Skyfall opened it, multiplied 6 by 7, switched to the test form, clicked the blank Notes field, typed 42 and checked the field. The original took 34.0 s including 7.2 s waiting for review, with nine planning decisions. The update took 16.6 s including 6.6 s waiting, with one model plan. Another updated trial took 9.9 s excluding review. Each run paused once to confirm the destination and value. Only short eligible calculations and uniquely identified fields can use this shortcut. Other tasks can still require several model requests.

## What was checked

| Check | Observed result |
| --- | --- |
| Bar, workspace and speech | 70 checks passed. Includes draft preservation, interruption controls, code fences, incomplete packets, duplicate callbacks and cancellation. |
| Input and review | 60 synthetic checks passed. Includes ambiguous windows, changing labels, input eligibility, readback, pointer movement and screen edges. |
| Fast routes | 34 checks passed with in-memory forms and local Qwen. Included two-page movement, wrong focus, different arithmetic, prior history and identifying whether a further action was requested. |
| Page and follow-up | One click moved from LAKE 74 to OCEAN 26 in 3.0 s. A prior revision then proposed Finish after entering text. Review prevented that click. The corrected version used a refreshed preview review, entered “Amber sunset” on request, read it back and stopped. Two actions, 3.9 s active, 9.4 s waiting for review. The heading and Finish button stayed unchanged. |
| Spoken computer task | Generated “Open the calculator” scored 0.91. Skyfall launched Windows Calculator, verified the window and synthesized “Calculator is open.” into memory. One action, 4.4 s after transcription, no reviews. |
| Chat | One press of Talk live handled two generated questions and produced spoken “four” and “five” with conversational context. Tapping the mic during a long reply stopped the stream and accepted new generated dictation. |
| Speech accuracy | 14 of 15 exact synthetic transcripts in both normal and shorter conversation endpoint tests. “Add one to that number” became “and one to that number” with confidence 0.72. The transcript stayed below both auto-send thresholds. The two accuracy checks report one mismatch each. Wake grammar recognized the generated wake and stop phrases and rejected an unrelated sample. |
| Stop | Pointer takeover and Ctrl + Alt + S each closed all four edges of the control border on separate input-free runs. |
| Visual planning | Both fast and detailed synthetic tests selected the right mock app, completed a workflow at COMPLETE 58, stopped at OCEAN 26 for a limited goal and proposed Blue lake for Notes. Guide identified LAKE 74 and Next. Watch waited, then recognized OCEAN 26. |

![Review pauses task input](docs/GlowReview.png)

The prior 0.9.0 checks also covered live Guide marks, preview refresh, Watch, a two-second microphone level check and local OpenCode proposals. See [the earlier verification notes](https://github.com/joelikeyan/Skyfall/blob/6c9c93c974bb584de0a64320b531d62a9d54b1ca/skyfall/windows-native/TESTING.md). The new audio trials used synthetic input and in-memory output. Human speech, echo handling, playback quality, mixed-DPI monitors, arbitrary Windows programs and a side-by-side Freefall session remain unmeasured.

## Reproduction

From the Windows source folder, use `.\Build.ps1 -Tests -Name SkyfallQA`. Add `-SpeechDirectory $voice` as described in [setup](README.md) for the packaged voice checks. Run a flag with `Start-Process .\SkyfallQA.exe -ArgumentList '--bar-tests' -Wait -PassThru`. Check the exit code and text output in the working directory.

| Flag | Purpose |
| --- | --- |
| `--bar-tests`, `--policy` | Synthetic state and input checks. |
| `--routes`, `--performance` | Fast-route tests and timing harness. Performance reports individual samples for this build in a text file beside the other test logs. Use the bundled speech build to include recognition samples. |
| `--check`, `--layout` | Load the UI, check local model availability and optionally render the fixtures. Only `--check` is also in the ordinary build. |
| `--fast`, `--plan`, `--guide`, `--watch` | Local vision checks against generated screens. No desktop control. |
| `--wake`, `--local-speech`, `--conversation-speech` | Generated audio. Local speech returns the count of mismatches, or a setup error. Voice, version and hardware can change the result. |
| `--meter-only` | Opens the default microphone for a two-second level test only. |
| `--services`, `--code-tests` | Synthetic prompts, offline dictation and local Ollama. Services exercises OpenCode, which must already be installed. The code test reports a skip when OpenCode is absent. |

For supervised tests build with `-Tests -Name SkyfallControlLab`, `SkyfallPageLab`, `SkyfallGuideLab`, `SkyfallWatchLab`, `SkyfallStopLab`, `SkyfallVoiceLab` or `SkyfallSpokenLab`. Launch just one at a time. For control, start with Calculator closed and use only the disposable form. For Page, Guide and Watch, select the test form with Ctrl + Alt + Space before sending the draft. In Watch, advance the page yourself. StopLab waits for interruption without sending input. VoiceLab routes two synthetic turns through Chat and in-memory speech synthesis when **Talk live** is clicked. SpokenLab sends the generated Calculator request through the Computer mic control and can open the real Calculator. Close any personal Calculator windows first.

## Limits

These results are individual observations. They do not establish parity with hosted real-time assistants, exact transcription of human speech, continuous video understanding, arbitrary app compatibility, unattended automation or physical multi-monitor operation. Android has separate [verification notes](https://github.com/joelikeyan/Skyfall/blob/skyfall/windows-0.8-android-0.6/ANDROID-0.6.md).
