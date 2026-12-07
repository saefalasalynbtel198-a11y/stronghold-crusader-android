#!/usr/bin/env bash
# Fetches the pinned runtime package (app/embedded-runtime.properties) for CI and refuses anything else (0.8.0).
#   get-runtime-r6.sh <output dir>        (needs GH_TOKEN with contents:read + actions:read, GITHUB_REPOSITORY)
# Source 1 (1.0.0 preparation): the permanent copy attached to the GitHub Release "runtime-r6" (made by the Release
#   workflow, mode archive-runtime), once that archive exists. Release assets do not expire.
# Source 2: the original artifact of the runtime run that was verified on the phone (run 44911670217).
# Source 3, once that artifact has expired: the same package re-uploaded by an earlier APK build as artifact
#   "shc-runtime-<version>-verified" (newest first; "shc-runtime-r6-verified" for r6).
# Whatever the source, the file must have the pinned size and SHA-256; nothing is ever rebuilt or substituted.
set -euo pipefail
out=$1
props="${SHC_RUNTIME_PROPS:-$(cd "$(dirname "$0")/../.." && pwd)/app/embedded-runtime.properties}"
get() { sed -n "s/^$1=//p" "$props"; }
sha=$(get sha256); size=$(get size); file=$(get file); run=$(get source_run); art=$(get source_artifact)
ver=$(get version)                                    # r6, r7, … (verified copies and archive are per version)
archive=${SHC_RUNTIME_ARCHIVE_RELEASE-runtime-$ver}   # GitHub Release that holds the permanent copy
verified="shc-runtime-$ver-verified"                  # artifact name of the copies re-uploaded by APK builds
repo=${GITHUB_REPOSITORY:?}
mkdir -p "$out"

accept() {  # $1 downloaded file: keep it if it is the pinned package
  local got_size got_sha
  got_size=$(stat -c %s "$1"); got_sha=$(sha256sum "$1" | cut -d' ' -f1)
  echo "  $file: $got_size bytes, SHA-256 $got_sha"
  if [ "$got_size" = "$size" ] && [ "$got_sha" = "$sha" ]; then
    mv "$1" "$out/$file"; rm -rf "$out/dl"; return 0
  fi
  echo "  ::warning::not the pinned package (expected $size bytes, $sha); ignored"
  return 1
}

fetch() {   # $1 artifact id, $2 description
  echo "trying $2 (artifact $1)"
  rm -rf "$out/dl" && mkdir -p "$out/dl"
  if gh api "repos/$repo/actions/artifacts/$1/zip" > "$out/dl/a.zip" && (cd "$out/dl" && unzip -oq a.zip && rm a.zip) \
     && [ -f "$out/dl/$file" ]; then
    accept "$out/dl/$file" && return 0
  fi
  return 1
}

fetch_archive() {
  [ -n "$archive" ] || return 1
  echo "trying the permanent archive (release $archive)"
  rm -rf "$out/dl" && mkdir -p "$out/dl"
  if gh release download "$archive" --repo "$repo" --pattern "$file" --dir "$out/dl" > /dev/null 2>&1 \
     && [ -f "$out/dl/$file" ]; then
    accept "$out/dl/$file" && return 0
  fi
  echo "  not available"
  return 1
}

if fetch_archive; then
  echo "source=permanent archive, release $archive" > "$out/source.txt"
else
  id=$(gh api "repos/$repo/actions/runs/$run/artifacts" --jq ".artifacts[] | select(.name == \"$art\" and (.expired | not)) | .id" | head -n1 || true)
  if [ -n "$id" ] && fetch "$id" "the original runtime run $run"; then
    echo "source=original run $run artifact $id" > "$out/source.txt"
  else
    ok=""
    for id in $(gh api "repos/$repo/actions/artifacts?name=$verified&per_page=30" \
        --jq '[.artifacts[] | select(.expired | not)] | sort_by(.created_at) | reverse | .[].id'); do
      if fetch "$id" "a verified copy from an earlier build"; then
        echo "source=verified copy, artifact $id" > "$out/source.txt"; ok=1; break
      fi
    done
    [ -n "$ok" ] || { echo "::error::runtime $ver ($sha) is not available from the archive, run $run or any verified copy: stop, do not substitute"; exit 1; }
  fi
fi
rm -rf "$out/dl"
echo "$sha  $file" > "$out/$file.sha256"
(cd "$out" && sha256sum -c "$file.sha256")
cat "$out/source.txt"
