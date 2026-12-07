# Third-party notices

SHC Port's APK contains the project's own code and **runtime r6**, a package of third-party software built into the
APK as `assets/runtime/shc-runtime.zip`. Each component below stays under its own licence. Full licence texts and
the source code are provided as described in [docs/SOURCE_CODE_AVAILABILITY.md](docs/SOURCE_CODE_AVAILABILITY.md);
the runtime package itself also carries a `licenses/` folder with the Debian copyright files and source pointers.

This file summarises; it is not legal advice. Items marked **open** are listed in SOURCE_CODE_AVAILABILITY.md.

Stronghold Crusader is not included. It is the property of its rights holder; SHC Port is an unofficial community
project and is not affiliated with or endorsed by Firefly Studios.

## Components in runtime r6

| Component | Version | Licence | Where in the runtime | Changed by the project? |
|---|---|---|---|---|
| Box64 (ptitSeb and contributors) | 0.3.8 | MIT | `bin/box64` | built from unmodified source; ELF interpreter path set at install time |
| Wine (the Wine project authors), x86-64 WoW64 build by Kron4ek | 11.0 | LGPL-2.1-or-later; Wine also contains third-party code under other free licences (its `libs/` directory, e.g. libjpeg-derived code from the Independent JPEG Group, zlib, libpng, lcms2, FAudio, mpg123) | `wine/` | yes: one 13-byte string (temporary directory) in `wine/bin/wineserver` and `ntdll.so`, see `runtime/scripts/patch-wine-tmpdir.py` |
| GNU C Library (glibc) | 2.41 | LGPL-2.1-or-later (some parts under other free licences, listed in its source) | `lib/aarch64-linux-gnu/` | yes: rebuilt from source with `runtime/glibc-android/android-seccomp.patch` |
| Xvfb (X.Org server, Debian package `xvfb`) | Debian trixie | MIT/X11-style licences | `x11/Xvfb` | yes: three path strings in the binary, see `runtime/scripts/patch-xvfb-paths.py` |
| xkbcomp, xdpyinfo, xkb-data (X.Org, Debian) | Debian trixie | MIT/X11-style | `x11/` | no |
| cnc-ddraw (FunkyFr3sh) | 7.0.0.0 | MIT | `cnc-ddraw/ddraw.dll` | no |
| Debian trixie arm64 libraries: 79 binary packages from 65 source packages (X11 client libraries, FreeType, fontconfig, libpng, zlib, expat, ALSA library, GCC runtime libraries, systemd client libraries, libxml2, nettle, elfutils, ncurses, pcre2, Vulkan loader, Wayland and others; exact list in `SOURCES-MANIFEST.md`) | trixie, archive state of 2026-11-21 | various free licences: MIT/X11, BSD, zlib, LGPL-2.1, GPL-2/GPL-3 (some dual-licensed), GPL-3 with the GCC Runtime Library Exception, Apache-2.0 (Vulkan loader), FreeType Project Licence, others | `lib/aarch64-linux-gnu/` | no (Mesa/LLVM driver files removed) |
| x86-64 helper libraries shipped with Box64 (`x64lib/`, 15 files): libgcc_s, libstdc++ 5 and 6 (GCC), OpenSSL 1.0/1.1, mbed TLS, libpng 1.2, libunwind | prebuilt binaries from the Box64 repository | GPL with GCC runtime exceptions (libgcc_s, libstdc++), OpenSSL/SSLeay licence, Apache-2.0 (mbed TLS), libpng licence, MIT | `lib/x86_64-linux-gnu/` | no (**open**: exact sources) |

The exact list of Debian packages, with versions and the matching source packages, is generated from the runtime
package itself: `SOURCES-MANIFEST.md` in the runtime r6 archive release.

## Acknowledgements required by some of these licences

* **FreeType:** SHC Port uses the FreeType library (© The FreeType Project, www.freetype.org), under the FreeType
  Project Licence.
* **OpenSSL / SSLeay (x86-64 helper libraries from Box64):** these libraries contain software developed by the OpenSSL
  Project for use in the OpenSSL Toolkit (www.openssl.org) and cryptographic software written by Eric Young.
  **Open:** confirm the exact acknowledgement wording required by those licences (see SOURCE_CODE_AVAILABILITY.md).
* **Independent JPEG Group:** Wine contains software based in part on the work of the Independent JPEG Group.

## Parts of the APK outside the runtime

| Component | Licence |
|---|---|
| SHC Port app code, game-sound ALSA plugin (`assets/audio/libasound_module_pcm_shc.so`, built from `app/nativesrc/alsa-shc/pcm_shc.c`, dynamically linked to the runtime's ALSA library), display test program (`assets/shc-display-test.exe`, built with mingw-w64) | the project's own code; **its licence has not been chosen yet** |
| mingw-w64 runtime and GCC support code statically linked into `shc-display-test.exe` | mingw-w64 runtime licences (permissive) and GCC Runtime Library Exception |

The app uses no other libraries (no AndroidX); JUnit is used only for tests and is not in the APK.

## Licence texts

The release bundle `third-party-licences.zip` contains this file, SOURCE_CODE_AVAILABILITY.md and the texts of the
GNU LGPL 2.1, GNU GPL 2 and 3 and the Apache License 2.0. The MIT/BSD-style licences, the FreeType Project Licence,
the OpenSSL licence and the GCC Runtime Library Exception are in the Debian copyright files inside the runtime
(`licenses/debian/`) and in the source archives.
