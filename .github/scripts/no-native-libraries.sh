#!/usr/bin/env bash
# Fails if a native library is in the history of HEAD, or of the given ref.
#
# History rather than the tree: a library that was added and then removed is still downloaded by
# every clone. It also catches a branch from before the history was rewritten to drop them (#692),
# which would bring all of them back.
#
# By name for the libraries and the archives that can hold one, and by size for the rest: a
# framework's binary has no extension. A new kind of large file has to be allowed here.
set -euo pipefail

ref="${1:-HEAD}"

libraries='\.(a|o|so(\.[0-9]+)*|dylib|jnilib|dll|lib|klib|rlib|dbg)$'
archives='\.(aar|jar|zip|tar|tgz|gz|xz)$'
allowed_archives='^(gradle/wrapper/gradle-wrapper\.jar|shared/libs/maven/rustls/.*/rustls-platform-verifier-[0-9.]+\.aar)$'
allowed_large='\.(png|xcstrings)$'

# -z, because git quotes a name that is not plain ASCII, and a quote hides its extension.
names="$(git log -z --format= --name-only --no-renames --diff-filter=A -m "$ref" | tr '\n\0' '?\n')"
found="$(
    grep -iE "$libraries" <<<"$names" || true
    grep -iE "$archives" <<<"$names" | grep -vE "$allowed_archives" || true
    git rev-list --objects "$ref" |
        git cat-file --batch-check='%(objecttype) %(objectsize) %(rest)' |
        awk '$1 == "blob" && $2 > 1000000 { sub(/^blob [0-9]+ /, ""); print }' |
        grep -vE "$allowed_large" || true
)"

if [[ -n "$found" ]]; then
    echo "::error::Native libraries, or files that can hold one, in the history of $ref. They come from pubky-core-ffi-fork's releases."
    # Indented, so that no file name is read as a workflow command.
    sort -u <<<"$found" | sed 's/^/  /'
    exit 1
fi
echo "No native library in the history of $ref."
