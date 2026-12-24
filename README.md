# Ponecode

Native Android chat client for a local OpenCode server. The app carries its own Node.js runtime and its own copy of `@opencode/server`, so nothing else has to be installed or paired.

## How it works

1. `server/` is a small launcher around `@opencode/server@2.6.7` and `@opencode/core@2.6.7`.
2. The GitHub Actions workflow installs those npm packages and packs them into `server.zip`.
3. The same workflow downloads a Termux Node.js LTS runtime (Node 24), repackages its ELF binary and shared libraries into `jniLibs`, and builds the Android app.
4. On first launch the app extracts `server.zip` into its private files directory, starts the bundled Node runtime, and connects to `http://127.0.0.1:4096`.
5. The Compose UI creates a session, sends prompts, polls messages, and renders the reply. Model and agent are stored in app preferences and sent when a session is created. The API key is read from and written to the global `opencode.json` under the selected model's provider, with app preferences kept as a fallback and the key still passed to the server process as a provider environment variable.
6. Under `Atur`, `Pilih model` and `Pilih agen` list choices from the running server (`GET /api/model` and `GET /api/agent`). `Impor JSON` reads an `opencode.json` or `opencode.jsonc` file, validates it, saves it as the server's global config at `home/.config/opencode/opencode.json`, takes `model`, `default_agent`, and the API key for the imported model's provider from the file when present, and restarts the server. The API key field loads the key for the selected provider from `opencode.json` and saves edits back to the same file.

## Repository layout

- `server/src/main.mjs`: starts the OpenCode server with app-private database, config, and workspace directories.
- `android/`: Kotlin and Jetpack Compose app.
- `scripts/prepare_termux_node.py`: resolves Termux package dependencies, stages the runtime as Android JNI libraries, and patches ELF sonames and run paths.
- `scripts/tap_text.py`: finds the screen coordinates of a labeled control in a `uiautomator` dump for the emulator smoke test.
- `.github/workflows/ci.yml`: server smoke test on Node 24, unit tests and debug APK build, and emulator smoke test.

## Builds

All builds and checks run in GitHub Actions. No local Android SDK or Node install is needed.

The workflow runs on every push to `main`:

- `server-smoke`: boots the server launcher on Node 24, waits for `GET /api/info` to return 200 with Basic auth, creates a session, and checks that `GET /api/model` and `GET /api/agent` return lists with a primary agent.
- `android-build`: packs the server bundle, stages the Termux Node runtime for arm64-v8a and x86_64, runs JVM unit tests for config import and model references, builds `app-debug.apk`, and uploads it as the `ponecode-debug-apk` artifact.
- `android-smoke`: installs the debug APK on an x86_64 Android 34 emulator, waits for the app to start its bundled Node runtime and OpenCode server, probes `/api/info`, `/api/model`, and `/api/agent`, creates a session, checks the main screen, opens `Atur`, and verifies the model, agent, and import controls.

## Current limitations

- The APK includes arm64-v8a and x86_64 runtimes. The arm64-v8a libs are for physical devices; x86_64 is included for emulator verification.
- The app must stay in the foreground for the embedded server to keep running.
- Native terminals (PTY) and file watchers are disabled in this prototype.
- Chat replies need a valid model reference and matching provider API key, entered or imported under `Atur`.
- `Impor JSON` replaces the global `opencode.json` (or `.jsonc`) file and deletes any existing `.jsonc` copy. The file must be a JSON object; JSONC comments and trailing commas are accepted. Imported `model`, `default_agent`, and the API key for the imported model's provider (or the only provider key when no model is set) are loaded into the app; keys for other providers stay in the file.
- Model and agent lists come from the running server. If the provider has no models or the server is not ready, the lists are empty and the manual model field remains available.
- API keys are stored in plaintext in the app-private `opencode.json` and mirrored in ordinary app preferences, not a hardware-backed keystore.

## Design notes

UI decisions and reasons are recorded in `docs/DESIGN.md`. Copy uses no em dash characters, contrast targets WCAG AA, and every control has a real action.
