# Skyfall

The standalone Android and Windows project is in `skyfall/`. Run Gradle there using the [build guide](skyfall/README.md#build-from-source).

- `core/` owns the local Ollama protocol, validation, cancellation, and confirmation for irreversible actions.
- `android/` owns the Android app and overlays. `windows/` owns the Windows controls and desktop integration.
- Keep tests offline and credential-free. Keep private app archives, signing keys, raw screenshots from live sessions and user data out of Git.
- Keep the MIT copyright and permission notice intact in the source tree and packages.
