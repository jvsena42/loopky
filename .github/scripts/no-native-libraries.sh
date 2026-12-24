#!/usr/bin/env bash
# Fails if a native library is in the history of HEAD, or of the given ref.
#
# History rather than the tree: a library that was added and then removed is still downloaded by
# every clone. It also catches a branch from before the history was rewritten to drop them (#692),
# which would bring all of them back.
set -euo pipefail

ref="${1:-HEAD}"
found="$(git log --format= --name-only --diff-filter=A -m "$ref" |
    { grep -E '\.(a|so|dylib|dll|dbg)$' || true; } | sort -u)"

if [[ -n "$found" ]]; then
    echo "::error::Native libraries in the history of $ref. They come from pubky-core-ffi-fork's releases; rebase onto the current main without them."
    echo "$found"
    exit 1
fi
echo "No native library in the history of $ref."
