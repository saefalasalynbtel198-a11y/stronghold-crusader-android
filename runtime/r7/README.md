# Runtime r7 (test, not yet approved for release)

Runtime r7 is the exact runtime r6 package with one change, approved by the owner on 2026-12-08 for testing:
`lib/x86_64-linux-gnu/` holds only `libgcc_s.so.1` from Debian trixie amd64 `libgcc-s1` 14.2.0-19, instead of the
15 prebuilt files that r6 copied from Box64 0.3.8's `x64lib/` folder. Reason: their exact build sources are not
recorded, three of them are GPL-licensed GCC libraries, and only `libgcc_s.so.1` is used (Wine's `ntdll.so` needs
it). See `docs/SOURCE_CODE_AVAILABILITY.md` and the review FINAL_LICENSING_AND_RUNTIME_REVIEW.md.

Nothing is rebuilt from source. `runtime/scripts/derive-runtime-r7.py` reads the pinned r6 package
(`r6.properties`, SHA-256 `da15d44c…dc56a`), copies every entry unchanged (same bytes, dates and permissions) and
changes only:

| Entry | Change |
|---|---|
| `lib/x86_64-linux-gnu/libgcc_s.so.1` | contents from Debian `libgcc-s1` 14.2.0-19 amd64 (checked against the signed Debian index, snapshot of 2026-11-21) |
| 14 other files in `lib/x86_64-linux-gnu/` | left out |
| `RUNTIME_VERSION`, manifest version line | `r6-…` → `r7-…` |
| `SHC_RUNTIME_MANIFEST` | the left-out files' entries removed |
| `licenses/SOURCES.txt` | its one line about `lib/x86_64-linux-gnu/` describes the Debian file |
| added `licenses/X86_64-LIBRARIES.txt`, `licenses/debian/libgcc-s1-amd64.copyright` | what the file is, its SHA-256 values, licence, source package; Debian's copyright file |

The script then compares r6 and r7 entry by entry and fails on any other difference. The derivation is
reproducible (CI derives twice and compares).

Workflow `.github/workflows/runtime-r7.yml`: derive + comparison, third-party source check of r7, and the same
qemu tests on r6 and r7 (runtime self-test, Wine with host x86-64 libraries hidden, Box64 + Wine syscall check),
whose results and loaded libraries must be identical. Runtime r6 stays pinned on every other branch and remains
the fallback.

Files: `r6.properties` (the input, copy of r6's pin), `r7.env` (the Debian package and version),
`test-derive-r7.sh` (self-test with fake packages), `compare-wine-qemu.sh` (hidden-library Wine run).
