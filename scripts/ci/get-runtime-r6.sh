#!/usr/bin/env bash
# Fetches the pinned runtime package (app/embedded-runtime.properties) for CI and refuses anything else (0.8.0).
#   get-runtime-r6.sh <output dir>        (needs GH_TOKEN with actions:read, GITHUB_REPOSITORY)
# Source 1: the original artifact of the runtime run that was verified on the phone (run 44911670217).
# Source 2, once that artifact has expired: the same package re-uploaded by an earlier APK build as artifact
#   "shc-runtime-r6-verified" (newest first). Either way the file must have the pinned size and SHA-256;
#   nothing is ever rebuilt or substituted.
set -euo pipefail
out=$1
props="$(cd "$(dirname "$0")/../.." && pwd)/app/embedded-runtime.properties"
get() { sed -n "s/^$1=//p" "$props"; }
sha=$(get sha256); size=$(get size); file=$(get file); run=$(get source_run); art=$(get source_artifact)
repo=${GITHUB_REPOSITORY:?}
mkdir -p "$out"

fetch() {   # $1 artifact id, $2 description
  echo "trying $2 (artifact $1)"
  rm -rf "$out/dl" && mkdir -p "$out/dl"
  if gh api "repos/$repo/actions/artifacts/$1/zip" > "$out/dl/a.zip" && (cd "$out/dl" && unzip -oq a.zip && rm a.zip) \
     && [ -f "$out/dl/$file" ]; then
    got_size=$(stat -c %s "$out/dl/$file"); got_sha=$(sha256sum "$out/dl/$file" | cut -d' ' -f1)
    echo "  $file: $got_size bytes, SHA-256 $got_sha"
    if [ "$got_size" = "$size" ] && [ "$got_sha" = "$sha" ]; then
      mv "$out/dl/$file" "$out/$file"; rm -rf "$out/dl"; return 0
    fi
    echo "  ::warning::not the pinned package (expected $size bytes, $sha); ignored"
  fi
  return 1
}

id=$(gh api "repos/$repo/actions/runs/$run/artifacts" --jq ".artifacts[] | select(.name == \"$art\" and (.expired | not)) | .id" | head -n1 || true)
if [ -n "$id" ] && fetch "$id" "the original runtime run $run"; then
  echo "source=original run $run artifact $id" > "$out/source.txt"
else
  ok=""
  for id in $(gh api "repos/$repo/actions/artifacts?name=shc-runtime-r6-verified&per_page=30" \
      --jq '[.artifacts[] | select(.expired | not)] | sort_by(.created_at) | reverse | .[].id'); do
    if fetch "$id" "a verified copy from an earlier build"; then
      echo "source=verified copy, artifact $id" > "$out/source.txt"; ok=1; break
    fi
  done
  [ -n "$ok" ] || { echo "::error::runtime r6 ($sha) is not available from run $run or any verified copy: stop, do not substitute"; exit 1; }
fi
echo "$sha  $file" > "$out/$file.sha256"
(cd "$out" && sha256sum -c "$file.sha256")
cat "$out/source.txt"
