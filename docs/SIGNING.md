# APK signing

## How SHC Port is signed

Every APK is signed automatically by GitHub Actions with the **Android debug key of the build machine**. The project
keeps no permanent signing key, no keystore file and no signing secrets in GitHub (owner's decision, kept for v1.0.0).

Each build machine creates its own debug key, so **every build has a different signing certificate**. Examples:

| Build | Signer certificate SHA-256 (start) |
|---|---|
| 0.9.0 | `ed9738bd…` |
| 0.9.1 | `5ff0aebc…` |
| 0.9.2 | `3bf1e6eb…` |
| 0.9.3 | `9ccc9e7e…` |

The certificate of a release APK is shown in the Release workflow's summary and can be checked with
`apksigner verify --print-certs SHC-Port-<version>.apk`.

## What this means for users

* **Fresh install:** works normally.
* **Update to a newer version, or reinstall of a rebuilt APK:** Android refuses to install an APK over an app with a
  different signing key ("App not installed" / "conflicts with an existing package"). The old app has to be
  uninstalled first.
* **Uninstalling deletes all app data**, including saved games, the imported game copy and the unpacked runtime.
  Export your saves first: [BACKUP_AND_UPDATES.md](BACKUP_AND_UPDATES.md).
* This applies to every future release as long as this signing approach is used.
* Debug-signed apps are marked debuggable: someone with USB-debugging access to your unlocked phone can read the
  app's private files. This is not reachable over the network.

The only way to allow in-place updates would be one permanent signing key used for every build. That is deliberately
not done (no permanent keys or secrets).

## Inactive code

`app/build.gradle` still contains two signing configurations that are used only when certain environment variables
or secrets exist (`SHC_KEYSTORE_*`, `SHC_SIGNING_KEYSTORE_FILE`), and `scripts/ci/signing.sh` / `scripts/ci/signing/`
hold an earlier seed-based design (`SHC_SIGNING_SEED`). None of them is used by any workflow; no such secrets exist.
They are left unchanged so that the tested build configuration stays exactly as it was, and they must not be
switched on without the owner's decision.
