# Windows 0.9.5 verification

These are supervised observations on one unlocked x64 Windows desktop with local Ollama and `skyfall-qwen3vl-iq4:latest` (Qwen3 VL 8B). Test builds can restrict the production control loop to selected windows. The release excludes the harness. The images in [docs](docs/) show generated examples.

## Opening installed games and apps in 0.9.5

| Check | Evidence and limits |
| --- | --- |
| Existing copy through Xbox | In the 0.9.4 trial, “Go to the Xbox app and install Halo Infinite” reused an open game page, verified Play and launched the game. The first matching window took 19.1 s across three steps, with zero Skyfall reviews. The game later exited while loading. |
| Direct Windows activation | “Open the app Halo Infinite” took 13.6 s to the initial window, with one step and zero reviews. That run also exited during startup. These times measure the early window signal only. |
| Retry with more graphics memory | The Skyfall preset occupied about 5 GiB of GPU memory. After a manual cache release via local Ollama, the same direct request detected a window in 12.9 s, with zero reviews. The game reached its own **Press Enter to Play** screen roughly 105 seconds after the request and stayed open for over five minutes. This observation does not establish the cause of the earlier exits. |
| Follow-up changes | Version 0.9.5 defers model loading, requests the same cache release when launching a new package or Xbox game, shows a passive waiting badge, distinguishes a window from a playable menu and watches for early exits. The running-package check matched the live game. The cache filter, splash handoff, delayed exit, install eligibility and status checks were exercised with synthetic data. A fresh end-to-end 0.9.5 game launch and a real new game installation remain unverified. |

### Repeating the checks

- Run `SkyfallQA.exe --policy` for synthetic launch, installation, progress, refusal and stale-target checks. These tests do not install games. A lookup, stop clause or model-suggested title cannot grant installation.
- Use `SkyfallQA.exe --catalog "Halo Infinite"` for a read-only installed-name match. It returns a yes/no result in `launcher-check.txt` without opening the game. Add `--running` to require a live window belonging to that package. This mode does not activate, capture or control the window.
- For a supervised live check on a PC where the title is already installed, use **Computer → Auto** and request “Go to the Xbox app and install Halo Infinite.” Verify the separate game window independently. Look for zero Skyfall reviews and the recorded Play step. A listing, Play button or launcher splash alone is insufficient.
- Validate a fresh installation separately only for an explicitly requested free or owned title. Confirm the exact game, edition, button, observed download status and absence of repeated submissions. The release cannot make platform setup decisions.

## Xbox game lookup in 0.9.3

| Check | Observed result |
| --- | --- |
| Launch and field discovery | The prior build launched the registered Xbox app but rejected its embedded search renderer. The updated code verifies the foreground app and the native child under the labelled games field. It checks focus and reads back the entire title before submitting. |
| Lookup in an open window | A direct request and a paraphrase both reached the matching game page in four stages with zero reviews. Two supervised test runs took 7.1 and 6.6 seconds. The first exact title match was a paid bundle. Skyfall read the labels on both cards with Windows OCR and selected the base game. |
| Final action | The live page offered **Play**. Skyfall identified it twice without pressing it. **Install** and **Install on this PC** were tested with synthetic controls. No game was installed, purchased or launched. A fresh launch and navigation in one run on the updated build remains unverified. |
| Interruption | An incomplete query, a missing menu or a foreground change stopped earlier test runs. The search now writes directly to the verified control, waits for the menu and checks the exact text again. Switching windows or moving the pointer during input still stops control. |
| Offline tests | 153 input and routing checks cover friends search, game bundles, unrelated windows, incomplete titles, changed search menus, look-alike links, ambiguous actions and off-target Play buttons. The interface suite passed 70 checks and the local model suite passed 34 scenarios. The generated speech test reproduced the earlier 14 of 15 exact transcriptions. The single low-confidence mismatch stayed in review. |

To repeat the navigation check, use **Computer → Auto** with a visible English Xbox game listing. Ask Skyfall to open Xbox and find a free or owned game by its full title. Verify the game heading and the primary button in Xbox against Skyfall’s reply and review count. Stop at the button. The test requires no game download. A missing or ambiguous result should end the task without selecting another listing.

## Approval and control checks in 0.9.2

| Scenario | Observed result |
| --- | --- |
| Reach before the prompt | In Auto, the test held the planner open while the pointer moved over a blank area of the disposable card. Skyfall paused before input. The pointer moved again during review. One approval resumed the task after 369 ms. Next changed LAKE 74 to OCEAN 26 and the task ended there. |
| Move to both approval buttons | In Review, the pointer crossed the 12-pixel threshold before each approval. Next and Finish both ran. Skyfall reported COMPLETE 58. Two steps, two reviews, no takeover. The observed handoffs took 350 and 324 ms. |
| Hover change and keyboard | An earlier test with Ctrl + Enter exposed an extra recheck when the button lost its highlight. Cancel sent no Finish click. The corrected build accepts a uniform hover tint clearing on a verified native button. Geometry, caption, focus or surrounding changes still invalidate that exception. |
| Calculate and enter a number | Skyfall opened Calculator, multiplied 6 by 7, switched to the named local form and entered 42 in the empty Notes field. The display and field both showed 42. Eight steps, zero reviews, one model plan per run. The two runs took 10.3 s and 14.8 s. |
| Follow-up on the same card | Next ran automatically. Only Finish needed approval and movement during review did not interrupt it. The card reached COMPLETE 58. Qwen initially mixed the Notes value 42 into its final answer. The repeat after the fix used Ctrl + Enter after another pointer movement. It reported COMPLETE 58 and left Notes at 42. The handoff took 351 ms. |
| App selection | “Please open Paint” used the registered Windows packaged app and verified the foreground process in 3.7 s with zero reviews. The original 0.9.2 checks covered only Xbox registration and synthetic cases for an old Explorer preview, a browser titled Xbox, absent and ambiguous Xbox matches, and install or purchase controls. |
| Stop | On separate input-free runs, active pointer takeover and the registered backup stop chord each removed all four edges. The existing copy held the primary shortcut during these tests. |
| Regressions | 124 input and routing checks, 70 interface and speech checks and 34 local model route checks passed. Both Fast and Detailed planners were exercised against generated screens. These counts exclude live supervision. |

![Amber means you can move the pointer and approve](docs/GlowReview.png)

### Design references

- [Freefall’s session loop](https://github.com/colonelpanic8/freefall/blob/cb284a88fc5c57250c62a48f1bab03c9db11e91e/src/session.rs#L1551-L1576) releases inputs for confirmation. Its [takeover guard](https://github.com/colonelpanic8/freefall/blob/cb284a88fc5c57250c62a48f1bab03c9db11e91e/src/backend/takeover.rs#L88-L107) waits for local activity to settle before accepting more work. Skyfall uses its own polling and cancellation logic with a 320 ms quiet period.
- [Buddy’s per-app controls](https://github.com/ghorbelhamdi/buddy-android/blob/18731f63598cdef629fd02f7fc4c6453637a2c76/app/src/main/java/app/buddy/assistant/AppPermissionsActivity.java#L27-L28) distinguish app choices and button rules. [Buddy’s guide](https://github.com/ghorbelhamdi/buddy-android/blob/18731f63598cdef629fd02f7fc4c6453637a2c76/docs/GUIDE.md#L109) describes its interactive review.
- [OpenAI’s desktop Computer Use guide](https://learn.chatgpt.com/docs/computer-use#permissions-and-approvals) describes foreground operation on Windows, per-app approvals and separate sensitive-action checks. [OpenAI’s computer-use developer guide](https://developers.openai.com/api/docs/guides/tools-computer-use) describes the action and observation loop. Skyfall uses local Qwen and its own Windows driver. No access to a private OpenAI implementation is assumed.

## Earlier Windows 0.9.0 and 0.9.1 measurements

The following historical results predate the new handoff logic. The previous eight-step Calculator tests required one review.

### Timing comparison

| Task | Windows 0.9.0 | Windows 0.9.1 | Measurement |
| --- | ---: | ---: | --- |
| Four-sentence Chat reply | 1.98 s | 0.50 s | First synthesized audio samples, median of 10 per build |
| One-number Chat reply | 0.163 s | 0.153 s | Same measurement, median of 6 per build |
| One-page plan and heading | 3.81 s | 0.94 s | First action decision through final answer on two generated screens, median of 10 per build |
| Calculator to a form | 26.8 s | 10.0 s | One matched eight-action desktop run per build, review time excluded |

For the first three rows, [PerformanceTests.cs](PerformanceTests.cs) alternated a short sky description and a page request, then asked for a single number. Two blocks ran in opposite version order with the same local model preloaded. The 0.9.0 comparison used the original code plus the test entry point and original whole-answer speech timing. The 0.9.1 trials used [SpeechFlow.cs](SpeechFlow.cs) and visible static labels for the generated native form. The prompts were held constant. The generated wording varied. Median long-answer lengths were 208.5 and 211.5 characters. The measurements were taken during development, before the final follow-up entry fix.

The audio clock starts at model request and stops when Windows speech synthesis first writes a sample above a small noise threshold to a 16 kHz in-memory stream. It excludes microphone capture, recognition time, actual speaker output and most window rendering overhead. The page test excludes real input and rendering. Its synthetic labels mirror the visible headings. The visual fallback has its own separate tests. Short-answer differences are too small to draw a reliable conclusion.

For the real desktop test, both runs started with Calculator closed. Skyfall opened it, multiplied 6 by 7, switched to the test form, clicked the blank Notes field, typed 42 and checked the field. The original took 34.0 s including 7.2 s waiting for review, with nine planning decisions. The update took 16.6 s including 6.6 s waiting, with one model plan. Another updated trial took 9.9 s excluding review. Each run paused once to confirm the destination and value. Only short eligible calculations and uniquely identified fields can use this shortcut. Other tasks can still require several model requests.

### What was checked in 0.9.1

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

The prior 0.9.0 checks also covered live Guide marks, preview refresh, Watch, a two-second microphone level check and local OpenCode proposals. See [the earlier verification notes](https://github.com/joelikeyan/Skyfall/blob/6c9c93c974bb584de0a64320b531d62a9d54b1ca/skyfall/windows-native/TESTING.md). The new audio trials used synthetic input and in-memory output. Human speech, echo handling, playback quality, mixed-DPI monitors, arbitrary Windows programs and a side-by-side Freefall session remain unmeasured.

## Reproduction

From the Windows source folder, use `.\Build.ps1 -Tests -Name SkyfallQA`. Add `-SpeechDirectory $voice` as described in [setup](README.md) for the packaged voice checks. Run a flag with `Start-Process .\SkyfallQA.exe -ArgumentList '--bar-tests' -Wait -PassThru`. Check the exit code and text output in the working directory.

| Flag | Purpose |
| --- | --- |
| `--bar-tests`, `--policy` | Synthetic state, review, handoff, stale target, app selection, game title matching and final button checks. |
| `--catalog` | Check which supported launchers are present without opening them. |
| `--routes`, `--performance` | Fast-route tests and timing harness. Performance reports individual samples for this build in a text file beside the other test logs. Use the bundled speech build to include recognition samples. |
| `--check`, `--layout` | Load the UI, check local model availability and optionally render the fixtures. Only `--check` is also in the ordinary build. |
| `--fast`, `--plan`, `--guide`, `--watch` | Local vision checks against generated screens. No desktop control. |
| `--wake`, `--local-speech`, `--conversation-speech` | Generated audio. Local speech returns the count of mismatches, or a setup error. Voice, version and hardware can change the result. |
| `--meter-only` | Opens the default microphone for a two-second level test only. |
| `--services`, `--code-tests` | Synthetic prompts, offline dictation and local Ollama. Services exercises OpenCode, which must already be installed. The code test reports a skip when OpenCode is absent. |

For the supervised review tests, build with `-Tests -Name SkyfallReviewLab` or `-Tests -Name SkyfallReachLab`. Both use a disposable card that the test selects for you. ReviewLab requests approval for Next and Finish. Move the pointer across the window before each decision. ReachLab leaves up to 45 seconds to move the pointer on an inert part of the card while planning. Verify that Next waits for review, then ends at OCEAN 26. The diagnostic file records threshold crossings and elapsed time without pointer coordinates. `SkyfallLaunchLab` offers only Paint and can open the real app. Close the test window when done.

For other supervised tests build with `-Tests -Name SkyfallControlLab`, `SkyfallPageLab`, `SkyfallGuideLab`, `SkyfallWatchLab`, `SkyfallStopLab`, `SkyfallVoiceLab` or `SkyfallSpokenLab`. Launch just one at a time. For control, start with Calculator closed and use only the disposable form. For Page, Guide and Watch, select the test form with Ctrl + Alt + Space before sending the draft. In Watch, advance the page yourself. StopLab waits for interruption without sending input. VoiceLab routes two synthetic turns through Chat and in-memory speech synthesis when **Talk live** is clicked. SpokenLab sends the generated Calculator request through the Computer mic control and can open the real Calculator. Close any personal Calculator windows first.

## Limits

These results are individual observations. They do not establish parity with hosted real-time assistants, exact transcription of human speech, continuous video understanding, arbitrary app compatibility, unattended automation or physical multi-monitor operation. Android has separate [verification notes](https://github.com/joelikeyan/Skyfall/blob/skyfall/windows-0.8-android-0.6/ANDROID-0.6.md).
