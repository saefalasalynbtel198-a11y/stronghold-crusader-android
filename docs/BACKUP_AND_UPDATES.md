# Backups, updates and uninstalling

## What the app keeps, and where it goes when you uninstall

| Data | Kept by the app | Deleted when SHC Port is uninstalled? |
|---|---|---|
| Your **original game folder** (the one you picked when importing) | no, only read once | **No**, it stays where it is |
| The app's copy of the game | yes (app storage) | **Yes** |
| Built-in runtime, unpacked (~800 MB) | yes | **Yes** (unpacked again after reinstalling) |
| Wine folder with **your saved games** | yes | **Yes** |
| Settings (controls, sound, display, overlay) | yes | **Yes** |
| Translation cache, logs | yes | **Yes** |
| Saves you exported with **Export saves…** to a folder outside the app | no | **No** |

Android gives no "keep app data" choice for this app, and its data is not part of Android's backups. Clearing the
app's storage in Android's settings has the same effect as uninstalling.

## Before uninstalling or reinstalling

1. Open SHC Port → **Export saves…** → choose a folder outside the app, for example `Download/SHC saves`.
2. Open that folder with a file manager and check that the `.sav` files are there.
3. Optional but recommended: copy the folder to a PC or cloud storage.
4. Make sure your original game folder is still on the phone, a memory card or a PC.

## Restoring after reinstalling

1. Install SHC Port and open it once (it unpacks the runtime).
2. **Import game folder…** → pick your original game folder.
3. **Start Game**, then save a game once and exit. The game creates its save folder on its first save; Import saves
   needs that folder to know where the saves belong.
4. **Import saves…** → pick the folder from step 1 above. Saves that already exist are never overwritten.

## Updating to a new version

Every build is signed with a different temporary key ([SIGNING.md](SIGNING.md)), so Android cannot update SHC Port in
place. For every new version: export saves → uninstall → install the new version → restore as above.

## Limits

* Only `.sav` files are exported and imported. If the game keeps other per-player data (for example options or
  progress outside save files), that is not included and is lost on uninstall. This has not been checked.
* Export/Import Saves was tested on the phone with v0.9.3 (both directions).
