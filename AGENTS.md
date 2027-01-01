# Skyfall

The standalone Windows app is in `skyfall/windows-native/`. Use its PowerShell [build guide](skyfall/windows-native/README.md). Run Gradle from `skyfall/` for the [Android workspace](ANDROID-0.6.md) and legacy Kotlin modules.

- `core/` owns the local Ollama protocol, validation, cancellation, and confirmation for irreversible actions.
- `android/` owns Android. `windows-native/` owns the WPF assistant and desktop control. Preserve the earlier Kotlin implementation in `windows/`.
- Keep tests offline and credential-free. Keep private app archives, signing keys, raw screenshots from live sessions and user data out of Git.
- Keep the MIT copyright and permission notice intact in the source tree and packages.
