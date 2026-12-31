# Windows 0.8.0 verification

The release and test programs use the same control loop. Only test builds contain the harness. The checks below used local Ollama with Qwen3 VL 8B. No live screen captures are included. The two previews in `docs/` use synthetic screens drawn by the layout test.

| Check | Observed result |
| --- | --- |
| Calculator and a disposable Windows text field | Eight actions, one window review, 25.5 seconds including 6.8 seconds waiting for review. The text field contained 42 after 6 × 7. |
| One-page navigation | Skyfall advanced from LAKE 74 to OCEAN 26, reported the new heading and stopped without pressing Finish. One click, zero reviews, 6.5 seconds. |
| End of workflow | Auto and detailed planning both continued to COMPLETE 58 when the request specified the entire workflow on synthetic pages. |
| Interruption | Pointer movement, a foreground switch and the registered backup shortcut each closed all four edge windows in separate sessions. |
| Selection | Ctrl + Alt + Space brought the target into the preview and preserved a draft without submitting it. |
| Local policy | 53 synthetic checks passed, including ambiguous windows, pane scrolling, text verification, pointer displacement and edge layout. |

![Amber border during action review](docs/GlowReview.png)

The initial one-page trial proposed an extra Finish step. The review blocked it. The updated planner distinguishes a requested page count from the entire workflow. The counter recognizes common English navigation labels. Other interfaces can still be misread. Multiple physical displays, mixed DPI and arbitrary applications require further testing. Timings describe individual trials.

For a supervised test, use `Build.ps1 -Tests -Name SkyfallControlLab`, `-Name SkyfallPageLab` or `-Name SkyfallStopLab`. These names select the two-window test, page test or interruption check. Start with Calculator closed. Use only the disposable targets. The first two programs prepare a draft and wait for Send. For the page test select Skyfall Lab with Ctrl + Alt + Space before sending. The interruption harness waits without sending input to another application.
