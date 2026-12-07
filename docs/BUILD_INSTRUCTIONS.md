# Build instructions

APKs are built by GitHub Actions. No signing keys, keystores or GitHub secrets are used: every build is signed
automatically with the build machine's Android debug key (see [SIGNING.md](SIGNING.md)).

## GitHub Actions

| Workflow | Trigger | What it does |
|---|---|---|
| `android-build.yml` (*Android build*) | push to `main`, pull requests, manual | repository hygiene, game-sound ALSA plugin, runtime r6 (exact pinned package) built into the APK, unit tests, lint, debug APK, APK checks (package, version, signature, runtime SHA-256, sound plugin), emulator smoke test, display/audio/input tests under qemu. Artifact **Stronghold-Crusader-Android-APK** (kept 90 days) |
| `release.yml` (*Release*) | manual (and `check` on release tooling changes in `release/**` branches) | publishes the APK of a tested *Android build* run without rebuilding it; makes the permanent runtime r6 archive. See [RELEASE_PROCEDURE.md](RELEASE_PROCEDURE.md) |
| `runtime-components.yml` | manual, or changes under `runtime/` | builds runtime packages from source (Box64, glibc) and pinned downloads (Wine, cnc-ddraw, Debian). The APK does **not** use its output automatically: the APK always embeds the pinned runtime r6 |

Test build download: repository → **Actions** → a green *Android build* run → **Artifacts** →
*Stronghold-Crusader-Android-APK* (a zip with `SHC-Port-<version>.apk`). Such a test build has its own signing key
(see SIGNING.md). Public releases come only from the Releases page.

## Runtime r6

The APK carries the runtime package pinned in `app/embedded-runtime.properties` (SHA-256 `da15d44c…dc56a`,
187,244,579 bytes), the one verified on the phone. `scripts/ci/get-runtime-r6.sh` takes it from, in this order:

1. the permanent archive: GitHub Release `runtime-r6` (made once by the Release workflow, mode `archive-runtime`);
2. the original artifact of runtime run 44911670217 (expires 2026-12-21);
3. a copy re-uploaded by an earlier *Android build* (artifact `shc-runtime-r6-verified`, 90 days).

Whatever the source, a file with another size or SHA-256 is refused and the build stops; the runtime is never
rebuilt or replaced silently.

## Local build (developers)

Requirements: JDK 17, Android SDK (`platforms;android-35`, `build-tools;35.0.0`), Gradle 8.11.1.

```bash
export ANDROID_HOME=$HOME/Android/Sdk
gradle :app:testDebugUnitTest      # unit tests (pure Java core)
gradle :app:lintDebug              # lint, fails on errors
gradle :app:assembleDebug          # → app/build/outputs/apk/debug/app-debug.apk
```

A local APK lacks the built-in runtime and the game-sound plugin unless the steps of `android-build.yml` that
prepare them are repeated (`scripts/ci/build-alsa-plugin.sh`, `scripts/ci/get-runtime-r6.sh`, `EmbedRuntime`).
Use the CI build for anything that should run the game.

## Install on a device

1. Allow your browser or file manager to install apps.
2. Open the APK and confirm (or `adb install SHC-Port-<version>.apk`).
3. If another SHC Port build is installed, it must be uninstalled first; export your saves before that
   ([BACKUP_AND_UPDATES.md](BACKUP_AND_UPDATES.md)).

## Troubleshooting

| Symptom | Fix |
|---|---|
| `SDK location not found` | set `ANDROID_HOME` or create `local.properties` with `sdk.dir=…` |
| Lint fails | open `app/build/reports/lint-results-debug.html` (uploaded as the *build-logs* artifact in CI) |
| `runtime r6 … is not available … do not substitute` | none of the three sources above has the pinned file any more: run Release → `archive-runtime` while a copy still exists |
| "App not installed" on the phone | a build with another signing key is installed: export saves, uninstall, install |
