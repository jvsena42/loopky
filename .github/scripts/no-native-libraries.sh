#!/usr/bin/env bash
# Fails if a native library is in the history of HEAD, or of the given ref.
#
# History rather than the tree: a library that was added and then removed is still downloaded by
# every clone. It also catches a branch from before the history was rewritten to drop them (#692),
# which would bring all of them back.
#
# By name for the libraries and the archives that can hold one, and by size for the rest: a
# framework's binary has no extension. A new kind of archive or large file has to be allowed below.
set -euo pipefail
export LC_ALL=C # or grep skips a name that is not valid UTF-8

ref="${1:-HEAD}"

libraries='\.(a|o|so(\.[0-9]+)*|dylib|jnilib|dll|lib|klib|rlib|dbg)$'
archives='\.(aar|jar|zip|tar|tgz|gz|xz)$'
allowed_archives='^(gradle/wrapper/gradle-wrapper\.jar|shared/libs/maven/rustls/.*/rustls-platform-verifier-[0-9.]+\.aar)$'
allowed_large='\.(png|xcstrings)$'

# -z, because git quotes a name that is not plain ASCII, and a quote hides its extension.
names="$(git log -z --format= --name-only --no-renames --diff-filter=A -m "$ref" | tr '\n\0' '?\n')"
large="$(git rev-list --objects "$ref" |
    git cat-file --batch-check='%(objecttype) %(objectsize) %(rest)' |
    awk '$1 == "blob" && $2 > 1000000 { sub(/^blob [0-9]+ /, ""); print }')"

failed=0
report() { # <what> <names>
    [[ -n "$2" ]] || return 0
    echo "::error::$1 in the history of $ref"
    # Indented, so that no file name is read as a workflow command.
    sort -u <<<"$2" | sed 's/^/  /'
    failed=1
}
report "Native library: they come from pubky-core-ffi-fork's releases" \
    "$(grep -iE "$libraries" <<<"$names" || true)"
report "Archive that is not in allowed_archives of $0" \
    "$(grep -iE "$archives" <<<"$names" | grep -vE "$allowed_archives" || true)"
report "File over 1 MB of a kind that is not in allowed_large of $0" \
    "$(grep -viE "$allowed_large" <<<"$large" || true)"

[[ $failed -eq 0 ]] || exit 1
echo "No native library in the history of $ref."
