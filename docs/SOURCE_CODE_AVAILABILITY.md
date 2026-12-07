# Source code availability and open licence questions (1.0.0 preparation)

Not legal advice. This document records what the project distributes, which licences ask for source code to be
made available, how the release provides it, and which questions are **not resolved** and should be settled (by
the owner, if needed with legal advice) before v1.0.0 is published.

## What is distributed

The APK, and the runtime r6 package inside it (`assets/runtime/shc-runtime.zip`, SHA-256 `da15d44c…dc56a`). The
runtime package is unchanged since 2026-11-21 and is the same in every APK. The components are listed in
[THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md).

## Which components need source code to be provided

| Component | Licence | Source to provide | How it is provided |
|---|---|---|---|
| Wine 11.0 (binary build by Kron4ek, two strings patched) | LGPL-2.1-or-later | Wine 11.0 source; how the binaries were built; the project's change | Wine 11.0 upstream tarball + Kron4ek Wine-Builds scripts at tag 11.0 (in the runtime archive); change: `runtime/scripts/patch-wine-tmpdir.py` (repository) |
| glibc 2.41 (rebuilt with a patch) | LGPL-2.1-or-later | the tarball that was built, the patch, the build script | tarball (SHA-256 pinned in `runtime/versions.env`, in the runtime archive); `runtime/glibc-android/`, `runtime/scripts/build-glibc.sh` (repository) |
| Debian packages under GPL/LGPL in the runtime (e.g. GCC runtime libraries, ALSA library, systemd client libraries, libgcrypt and others: the exact list is generated) | GPL-2/3, LGPL-2.1 | the Debian source packages of exactly the shipped versions | all Debian source packages of shipped binaries (not only GPL/LGPL ones), identified and downloaded by `scripts/release/collect-runtime-sources.py` from snapshot.debian.org, checked against the signed Debian index, in the runtime archive |
| Xvfb (Debian `xvfb`, three strings patched) | MIT/X11 | not required | Debian `xorg-server` source in the runtime archive; change: `runtime/scripts/patch-xvfb-paths.py` |
| Box64 0.3.8, cnc-ddraw 7.0.0.0 | MIT | not required | source archives in the runtime archive anyway |
| Box64's prebuilt x86-64 libraries (`lib/x86_64-linux-gnu/`) | GCC libraries: GPL with runtime exception; OpenSSL, mbed TLS, libpng, libunwind: permissive | GCC sources of the exact versions | **open**, see 2. below |

The project's own build scripts and patches are in the repository; GitHub attaches the repository source of the
release tag to every release automatically.

## How the release provides it

1. Once, before the first public release: Release workflow, mode `archive-runtime`, creates the GitHub Release
   `runtime-r6` (marked pre-release, never "latest") holding the runtime package, the Debian and upstream source
   archives, `SOURCES-MANIFEST.md` (every file with SHA-256) and `third-party-licences.zip`.
2. The v1.0.0 release links to that archive and carries `third-party-licences.zip`. Mode `publish` refuses to run
   while the archive or its source manifest is missing.

Both are offered from the same place as the APK (this repository's Releases page), without conditions.

### How the Debian sources are identified

The runtime build (run 44911670217, 2026-11-21 14:07 UTC) did not record Debian package versions. The script reads the
Debian archive as it was at that time (snapshot.debian.org, signature checked with the Debian archive keyring),
downloads each candidate binary package and compares its files with the runtime's files. A package counts as shipped,
with that version, only if at least one of its files is byte-identical in the runtime. Patched files (Xvfb) and the
rebuilt glibc are reported separately, and any runtime file that no package explains is reported as an open item.
Result on the real runtime r6 package (Release workflow `check`, run 47908544722, 2026-12-07): **complete, no open
items.** Debian archive state: snapshot of 2026-11-21 (Release dated 09:15 UTC, unchanged until 20:00, so it is the
state the 14:07 build used). 79 Debian binary packages are shipped, from 65 source packages (alsa-lib, audit, brotli,
bzip2, elfutils, expat, fontconfig, freetype, gcc-14, glibc, libbsd, libcap-ng, libcap2, libdrm, libedit, libffi,
libfontenc, libglvnd, libice, libmd, libpng1.6, libselinux, libsm, libunwind, libx11, libxau, libxaw, libxcb,
libxcomposite, libxcursor, libxdmcp, libxext, libxfixes, libxfont, libxi, libxinerama, libxkbfile, libxml2, libxmu,
libxpm, libxrandr, libxrender, libxshmfence, libxt, libxtst, libxv, libxxf86dga, libxxf86vm, libzstd, lm-sensors,
ncurses, nettle, pcre2, pixman, systemd, util-linux, vulkan-loader, wayland, x11-utils, x11-xkb-utils, xft,
xkeyboard-config, xorg-server, xz-utils, zlib); 20 candidates are not in the runtime (Mesa/LLVM drivers removed,
data-only packages). Every source file was downloaded and checked against the signed index: 221 MB Debian sources,
69 MB upstream (Wine 11.0, Kron4ek scripts at tag 11.0, glibc 2.41 tarball matching the pinned SHA-256, Box64 v0.3.8,
cnc-ddraw v7.0.0.0). The full list with SHA-256 values is in the run's summary and becomes `SOURCES-MANIFEST.md` in
the archive.

## Open questions (to resolve before publishing)

1. **Licence of the project's own code.** No licence has been chosen. Without one, others may not reuse the code. The
   owner should decide (for example MIT, Apache-2.0 or GPL-3.0-or-later) or decide to publish without one.
2. **Box64's prebuilt x86-64 libraries.** `lib/x86_64-linux-gnu/` holds binaries copied from Box64's `x64lib/` folder:
   libgcc_s.so.1 and libstdc++.so.6 (GCC, build origin not recorded), libstdc++.so.5 (GCC 3.3.6, built by Mageia),
   OpenSSL 1.0.x and 1.1.1n (one built with Red Hat's GCC 4.4.7), mbed TLS (built with Debian's GCC 12), libpng 1.2.54,
   libunwind. The GCC libraries are under the GPL with a runtime exception, which still requires the corresponding
   source when the library binaries themselves are distributed; their exact source versions cannot be determined from
   the files. Options: (a) find the exact sources (e.g. Mageia's gcc 3.3.6-19.mga9 source package; for the others
   ask Box64's maintainers), (b) a future runtime revision without the libraries the game does not need (this would
   change runtime r6 and needs the owner's approval and a new phone test), (c) obtain legal advice. Unresolved.
3. **OpenSSL / SSLeay acknowledgement wording.** The old OpenSSL licences ask for specific acknowledgement sentences in
   documentation and advertising. THIRD_PARTY_NOTICES.md states the acknowledgement in summary form; the exact wording
   should be checked against those licence texts.
4. **Licence texts inside the APK.** The runtime's `licenses/` folder has `SOURCES.txt`, the Box64 licence, the Wine
   and Xvfb modification notes, the glibc patch and the Debian copyright files; the Debian files refer to the system's
   `/usr/share/common-licenses/` for the GPL/LGPL texts, which is not in the runtime, and the `check` run found **no
   Wine licence file** (LICENSE/COPYING) in the runtime's `wine/` folder. So the APK alone does not carry the LGPL text.
   The release page carries the texts (`third-party-licences.zip`); whether that is enough, or whether the texts must
   also be inside the app (a later runtime revision or an in-app licence screen, both app/runtime changes not made now),
   is for the owner to decide.
5. **LGPL and replacing libraries.** The LGPL lets users run modified versions of the library. Inside an Android app's
   private storage, users cannot replace the runtime's files without rebuilding the APK. Everything needed to rebuild
   the APK with a modified runtime is public (repository, scripts, sources), and debug-signed builds install on any
   phone, which is the usual answer for apps; this is noted, not legally assessed.
6. **Kron4ek build of Wine.** The runtime uses Kron4ek's "vanilla" Wine 11.0 build. Whether that build applies any
   changes to the upstream source should be confirmed from Kron4ek's build scripts (included in the archive).
7. **Trademark.** The name "Stronghold Crusader" is used only to say which game the app runs, with a non-affiliation
   statement (README, release notes, app start screen). The app's name "SHC Port" and package name do not use the
   trademark in full; no logos or game art are included.
