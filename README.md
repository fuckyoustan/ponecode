# Ponecode

Native Android chat client for a local OpenCode server. The app carries its own Node.js runtime and its own copy of `@opencode/server`, so nothing else has to be installed or paired.

## How it works

1. `server/` is a small launcher around `@opencode/server@2.6.7` and `@opencode/core@2.6.7`.
2. The GitHub Actions workflow installs those npm packages and packs them into `server.zip`.
3. The same workflow downloads a Termux Node.js LTS runtime (Node 24), repackages its ELF binary and shared libraries into `jniLibs`, and builds the Android app.
4. On first launch the app extracts `server.zip` into its private files directory, starts the bundled Node runtime, and connects to `http://127.0.0.1:4096`.
5. The Compose UI creates a session, sends prompts, polls messages, and renders the reply. Model settings (provider/model reference and API key) are stored in app preferences and passed to the server process as environment variables.

## Repository layout

- `server/src/main.mjs`: starts the OpenCode server with app-private database, config, and workspace directories.
- `android/`: Kotlin and Jetpack Compose app.
- `scripts/prepare_termux_node.py`: resolves Termux package dependencies, stages the runtime as Android JNI libraries, and patches ELF sonames and run paths.
- `.github/workflows/ci.yml`: server smoke test on Node 24, debug APK build, and emulator smoke test.

## Builds

All builds and checks run in GitHub Actions. No local Android SDK or Node install is needed.

The workflow runs on every push to `main`:

- `server-smoke`: boots the server launcher on Node 24, waits for `GET /api/info` to return 200 with Basic auth, then creates a session.
- `android-build`: packs the server bundle, stages the Termux Node runtime for arm64-v8a and x86_64, assembles `app-debug.apk`, and uploads it as the `ponecode-debug-apk` artifact.
- `android-smoke`: installs the debug APK on an x86_64 Android 34 emulator, waits for the app to start its bundled Node runtime and OpenCode server, probes `/api/info`, creates a session, and checks the main screen text.

## Current limitations

- The APK includes arm64-v8a and x86_64 runtimes. The arm64-v8a libs are for physical devices; x86_64 is included for emulator verification.
- The app must stay in the foreground for the embedded server to keep running.
- Native terminals (PTY) and file watchers are disabled in this prototype.
- Chat replies need a valid model reference and matching provider API key, entered under `Atur`.
- The API key is stored in ordinary app preferences, not a hardware-backed keystore.

## Design notes

UI decisions and reasons are recorded in `docs/DESIGN.md`. Copy uses no em dash characters, contrast targets WCAG AA, and every control has a real action.
