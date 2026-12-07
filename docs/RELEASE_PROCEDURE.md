# Release procedure (proposed for v1.0.0)

A release publishes **the exact APK that was tested on the phone**. Nothing is rebuilt at release time, and every
step that changes something public needs the owner's approval first. The workflow is `.github/workflows/release.yml`;
it never publishes on a tag push.

| Step | Who | Changes something public? |
|---|---|---|
| 1. Resolve the open licence questions (docs/SOURCE_CODE_AVAILABILITY.md) and decide the project licence | owner | no |
| 2. Archive runtime r6: Actions → **Release** → Run workflow → mode `archive-runtime` | after approval | yes: creates the `runtime-r6` archive release (pre-release, not "latest") |
| 3. Version commit: `appVersionName '1.0.0'`, `appVersionCode 29` in `app/build.gradle` (only change) | after approval | no (branch commit) |
| 4. Build: Actions → **Android build** → Run workflow on that branch; all three jobs must pass | automatic | no (test artifact) |
| 5. Phone test of that exact APK (see below) | owner | no |
| 6. Record the candidate in `release/candidate.env` (VERSION 1.0.0, run number, APK SHA-256, APPROVED_FOR_RELEASE=yes) | owner approves the commit | no |
| 7. Check: Release → mode `check` (also runs by itself on that commit) | automatic | no |
| 8. Main branch: bring the release branch to `main` (README is the first thing visitors see) | owner approval required | yes |
| 9. Publish: Release → mode `publish` (optionally `draft` first, to look at the page before it goes public) | owner approval required | yes: tag `v1.0.0` on the tested commit + stable release |
| 10. After publishing: download the APK from the release page, compare its SHA-256, install it once on the phone | owner | no |

Notes on the steps:

* **Step 2 before 2026-12-21 if possible.** The original runtime artifact expires then; copies made by later builds
  last 90 days each (the build of step 4 makes a new one). Once the archive exists, builds no longer depend on
  expiring artifacts.
* **Step 3** creates a new APK with a new signing key. It is a different file from the tested 0.9.3, which is why
  step 5 is needed. Installing it on the phone requires exporting saves and uninstalling 0.9.3 (the owner decides when).
* **Step 5, phone check of the 1.0.0 APK:** installs after uninstalling 0.9.3 (saves exported first); runtime unpacks;
  game imports and starts; 10 minutes of play; touch, sound and music; Stretch to full screen; Tear-free presentation on
  and off; Export saves and Import saves; the About/start screen shows 1.0.0.
* **Step 6** is the owner's approval in writing: `publish` refuses unless `APPROVED_FOR_RELEASE=yes`, the APK's SHA-256
  matches the tested file, the build run passed every job, the commit's versionName is 1.0.0, the APK contains runtime
  r6 (pinned SHA-256, stored), the game-sound plugin and no game files, the public notes
  `docs/release-notes/v1.0.0.md` exist, and the runtime archive with its source manifest exists.
* **Step 7** must be green before step 9. Its summary shows every check and the signer certificate.
* **Step 9** creates the tag on the commit the APK was built from, a stable release marked "latest" (not a
  pre-release), the APK, its `.sha256` and `third-party-licences.zip`, and appends the APK's SHA-256, run number and
  commit to the public notes. It refuses to touch an existing release or a tag on another commit.
* The APK artifact of the build must still exist at step 9 (kept 90 days after step 4).

## Main branch

`main` currently holds only the first README. Publishing does not require `main`, but the repository's front page
shows `main`. Proposed: after approval, fast-forward or merge the release branch into `main` before step 9, so the
public README, notices and workflow are what visitors see. Old open pull requests #1–#8 (BUILD 1–3) should be closed
or labelled at the same time, with approval.
