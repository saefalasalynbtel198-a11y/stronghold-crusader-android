# Runtime package (runtime r6, in use)

The game is a 32-bit x86 Windows program. On an ARM64 Android device SHC Port runs it with this runtime, built into
the APK since 0.8.0. The package in use is **runtime r6**, pinned in `app/embedded-runtime.properties`
(SHA-256 `da15d44c028e4bf3a13187696bdbd05aa153fe5691b3f4bd0e113fb60e2dc56a`, 187,244,579 bytes). It was built by
the *Runtime components* workflow (run 44911670217, 2026-11-21) and verified on the phone; it is not rebuilt or
changed for releases.

**On branch `runtime/r7` (test, not yet phone-tested):** the APK embeds **runtime r7** instead: r6 with
`lib/x86_64-linux-gnu/` holding only Debian trixie amd64 `libgcc_s.so.1`, every other file byte-identical
(SHA-256 `4139fef9…5233`, 182,815,867 bytes). See [r7/README.md](r7/README.md). r6 remains the fallback.

| Layer | Component | Licence | Status |
|---|---|---|---|
| x86-64 → ARM64 CPU translation | Box64 0.3.8 | MIT | in use (phone-tested) |
| Windows API, 32-bit via WoW64 | Wine 11.0 x86-64 WoW64 build (Kron4ek), `/tmp` path patched | LGPL-2.1+ | in use (phone-tested) |
| DirectDraw → OpenGL/GDI | cnc-ddraw 7.0.0.0 | MIT | in use (phone-tested) |
| ARM64 C library | glibc 2.41 rebuilt with `glibc-android/android-seccomp.patch` (Android's seccomp filter) | LGPL-2.1+ | in use (phone-tested) |
| ARM64 libraries for Box64, Wine and X | Debian trixie arm64 packages (`mmdebstrap --variant=extract`) | various free licences (copyright files shipped) | in use (phone-tested) |
| Display server | Debian Xvfb (paths patched) + xkbcomp; picture read by the app from Xvfb's framebuffer file | MIT/X11 | in use (phone-tested) |
| Game sound | ALSA plugin of the app (`app/nativesrc/alsa-shc/`) → app → Android AudioTrack | project code | in use (phone-tested) |

Licences and source code: [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md),
[docs/SOURCE_CODE_AVAILABILITY.md](../docs/SOURCE_CODE_AVAILABILITY.md).

## Where builds get runtime r6

`scripts/ci/get-runtime-r6.sh`, in this order: the permanent archive (GitHub Release `runtime-r6`, made once by the
Release workflow in mode `archive-runtime`), the original artifact of run 44911670217 (expires 2026-12-21), copies
re-uploaded by earlier APK builds (90 days each). Anything with another size or SHA-256 stops the build.

Why WoW64 rather than Box86: Box86 needs 32-bit ARM execution, which newer ARM cores no longer
provide; Box64's own Wine guide lists the x86-64 WoW64 Wine build as the configuration that runs
32-bit Windows programs with Box64 alone.

## Package format

`assemble-runtime.sh` stages the tree below and `package_runtime.py` writes `shc-runtime-<version>.zip`.
Zip cannot hold symlinks or exec bits, so they are listed in `SHC_RUNTIME_MANIFEST` (`x <path>`, `l <path> <target>`);
`core/RuntimeArchive.java` validates every path (no zip-slip, no links leaving the root) and recreates them on device.

## On-device layout

```
files/runtime/
  RUNTIME_VERSION
  bin/box64
  lib/aarch64-linux-gnu/...   glibc + X11/GL/audio client libraries (ARM64)
  lib/x86_64-linux-gnu/...    x86-64 libraries Box64 cannot wrap natively
  wine/bin/wine ...           Wine x86-64 WoW64 build
files/prefix/wine/            Wine prefix (drive_c, dosdevices/d: → imported game folder)
```

`RuntimeStatus.java` checks for `bin/box64`, `wine/bin/wine` and `RUNTIME_VERSION`;
`WineLaunchPlan.java` builds the command line and environment for this layout.

## Building inputs locally

```bash
sudo apt-get install gcc-aarch64-linux-gnu cmake ninja-build file mmdebstrap unzip xz-utils
bash runtime/scripts/build-box64.sh
bash runtime/scripts/fetch-components.sh
sudo bash runtime/scripts/build-userland.sh
bash runtime/scripts/assemble-runtime.sh     # → runtime/out/shc-runtime-*.zip
```

Outputs go to `runtime/out/` (ignored by git).
