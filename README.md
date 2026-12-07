# SHC Port — Stronghold Crusader on Android (unofficial)

SHC Port is an Android app that runs **your own copy** of the original PC game Stronghold Crusader on an ARM64 phone.
The Windows game runs unchanged: Wine provides Windows, Box64 translates the x86 code to ARM, Xvfb and cnc-ddraw put
the picture on the screen, and touch controls are turned into the game's own mouse and keyboard input.

> **Unofficial community project.** Not affiliated with, endorsed by or connected to Firefly Studios.
> "Stronghold Crusader" is a trademark of its owner and is used here only to say which game the app runs.
> **No game files are included.** You need your own legally obtained copy of the game.

## Status: v1.0.0

The game can be played. Tested on one phone with one copy of the game:

| | |
|---|---|
| Tested phone | Xiaomi 25053PC47G, Android 16, arm64 |
| Tested game copy | the owner's DRM-free Stronghold Crusader (game executable file version 1.0.0.1) |
| Works on that phone | game start, play, touch controls, game sound and music, Stretch to full screen, display resolution settings, tear-free presentation, performance overlay, Export saves / Import saves |
| Not tested | other phones and Android versions, other copies of the game (including Stronghold Crusader HD from GOG/Steam), very long sessions |

The copy-protected 2008 disc release (SecuROM) cannot run under Wine. See [Known issues](#known-issues).

## Requirements

* Android 8.0 or newer on an **ARM64** (arm64-v8a) device. The app installs on other devices but cannot run the game
  there; it tells you so.
* About **1 GB of free storage** for the app and its built-in runtime, plus about 1 GB for your game files.
* Your own Stronghold Crusader installation folder (the folder with `Stronghold Crusader.exe`, `gm/`, `gfx/`, `fx/`,
  `maps/`), copied to the phone.

## Installing

1. On the [Releases page](../../releases/latest), download `SHC-Port-1.0.0.apk`. If you want, compare its SHA-256 with
   the value on the release page.
2. Open the downloaded file on the phone. Allow your browser or file manager to install apps if Android asks.
   Android or Play Protect may warn that the app is from an unknown developer or was built for an older Android
   version: this app is not from the Play Store and targets Android 9 on purpose (needed to run the runtime).
3. **If an earlier SHC Port is installed, read [Updating](#updating-and-reinstalling) first.**
4. Open SHC Port. On first start it unpacks its built-in runtime (about 800 MB); this takes a little while once.
5. Copy your game folder to the phone (USB cable, SD card or a file-sync app), then in the app tap
   **Import game folder…**, pick that folder and allow access. The app copies the files into its own storage; the
   folder you picked is never changed.
6. Tap **Start Game**.

Touch controls, display and sound options are under **Settings**. Details: [Importing your game files](docs/ASSET_IMPORT_GUIDE.md),
[Touch controls](docs/TOUCH_CONTROLS.md).

## Your data: read this before uninstalling

**Uninstalling SHC Port deletes everything the app keeps**: the imported game copy, the unpacked runtime, the Wine
folder with **all your saved games**, settings and caches. Android offers no "keep data" option for this app, and
the app's data is not included in Android backups.

Before you uninstall or reinstall:

1. In the app, tap **Export saves…** and choose a folder **outside the app** (for example `Download/` or `Documents/`).
   Check that the `.sav` files are there. Copying that folder to a PC or cloud storage as well is a good idea.
2. Keep your **original game folder** somewhere outside the app (on the phone, a PC or a memory card). The app only
   keeps its own copy, and that copy is deleted with the app.

After reinstalling: import the game folder again, start the game and save once (so the game creates its save folder),
then tap **Import saves…** and pick the exported folder. Existing saves are never overwritten.

Only the game's `.sav` save files are exported. Full guide: [Backups, updates and uninstalling](docs/BACKUP_AND_UPDATES.md).

## Updating and reinstalling

Every SHC Port build is signed automatically by GitHub with a new temporary key (Android "debug" signing; the project
keeps no permanent signing key). Android only updates an app in place when the new APK has the same signing key, so:

* **A new version cannot be installed over an older one.** Android shows "App not installed" or a conflict message.
* To update: **export your saves, uninstall the old app, install the new one**, import the game and your saves again
  (steps above).
* This applies to every future version as well.

Details and the reasons: [Signing](docs/SIGNING.md).

## Known issues

* Only one phone and one game copy have been tested (see Status).
* Without **Tear-free presentation** (Settings → Performance experiments), the picture can tear while scrolling. Turning it on
  fixed this on the tested phone; it is off by default.
* Frame rate varies: the game sometimes holds 60 FPS and sometimes drops below.
* Occasional short sound stutter (Android reports no buffer underruns).
* The other options under Settings → Performance experiments are for testing; leave them off unless you want to
  measure something. "All experiments off" restores the defaults.
* Updating always needs an uninstall (see above).
* Multiplayer, the map editor and help files are not supported.

## Building it yourself

Everything is built by GitHub Actions from this repository: see [Build instructions](docs/BUILD_INSTRUCTIONS.md).
The runtime (Box64, Wine, Debian libraries, glibc, Xvfb, cnc-ddraw) is the pinned package "runtime r6", kept
permanently as described in [runtime/README.md](runtime/README.md).

## Licences

SHC Port includes third-party software under its own licences (Box64, Wine, glibc, Xvfb, cnc-ddraw, Debian
libraries and others): see [Third-party notices](THIRD_PARTY_NOTICES.md) and
[Source code availability](docs/SOURCE_CODE_AVAILABILITY.md). The licence for the project's own code has not been
chosen yet.

## Documentation

| Document | Content |
|---|---|
| [BACKUP_AND_UPDATES](docs/BACKUP_AND_UPDATES.md) | Saves, uninstalling, reinstalling, updating |
| [ASSET_IMPORT_GUIDE](docs/ASSET_IMPORT_GUIDE.md) | Importing your game folder and saves |
| [TOUCH_CONTROLS](docs/TOUCH_CONTROLS.md) | Gestures and settings |
| [SIGNING](docs/SIGNING.md) | How APKs are signed and why updates need an uninstall |
| [BUILD_INSTRUCTIONS](docs/BUILD_INSTRUCTIONS.md) | How the APK is built and checked |
| [RELEASE_PROCEDURE](docs/RELEASE_PROCEDURE.md) | How a release is made from the tested build |
| [THIRD_PARTY_NOTICES](THIRD_PARTY_NOTICES.md) / [SOURCE_CODE_AVAILABILITY](docs/SOURCE_CODE_AVAILABILITY.md) | Licences and source code |
| [ARCHITECTURE](docs/ARCHITECTURE.md) | How the runtime stack fits together |
| [KNOWN_ISSUES](docs/KNOWN_ISSUES.md), [RELEASE_NOTES](docs/RELEASE_NOTES.md), [EXECUTION_TRACKER](docs/EXECUTION_TRACKER.md) | Development history (internal) |

## Quick facts

| | |
|---|---|
| Package | `io.github.saefalasalynbtel198.shcport` |
| Android | 8.0 (API 26) or newer, ARM64; targetSdk 28 (needed to run the runtime; not for Google Play) |
| Permissions | none |
| Signing | automatic Android debug signing per build (see [Signing](docs/SIGNING.md)) |
