**Not an app release.** This is the permanent archive of **runtime r6**, the runtime package built into SHC Port
(Box64 0.3.8, Wine 11.0, glibc 2.41 with the project's Android patch, Debian trixie arm64 libraries, Xvfb,
cnc-ddraw 7.0.0.0). To play, download the APK from the latest SHC Port release instead.

* `shc-runtime-r6-….zip` (+ `.sha256`): the exact package verified on the phone on 2026-11-21 (Runtime components run
  44911670217), SHA-256 `da15d44c028e4bf3a13187696bdbd05aa153fe5691b3f4bd0e113fb60e2dc56a`. Later APK builds take it
  from here; anything with another SHA-256 is refused.
* `shc-runtime-r6-sources-debian.tar`, `shc-runtime-r6-sources-upstream.tar`: the source code of the third-party
  components, listed with SHA-256 values in `SOURCES-MANIFEST.md`.
* `third-party-licences.zip`: notices and licence texts.

How the sources were identified: `docs/SOURCE_CODE_AVAILABILITY.md` in the repository.
