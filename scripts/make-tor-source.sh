#!/bin/sh
# Makes the source archive of the Tor resources that the packaged eCash Nest contains, to attach to each
# GitHub release (GPL-3.0 corresponding source; see NOTICE). The version must match build.gradle's
# com.sparrowwallet:resource-exec-tor-gpl dependency.
# Usage: scripts/make-tor-source.sh [output-folder]
set -eu
VERSION=$(sed -n 's/.*resource-exec-tor-gpl:\([0-9.]*\).*/\1/p' "$(dirname "$0")/../build.gradle")
OUT=${1:-.}
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
NAME=kmp-tor-resource-$VERSION
git -c advice.detachedHead=false clone --quiet --depth 1 --branch "$VERSION" \
    https://github.com/sparrowwallet/kmp-tor-resource.git "$WORK/$NAME"
# Tor, OpenSSL, libevent, xz and zlib: the sources the Tor binaries are built from (not OpenSSL's own test-only submodules)
git -C "$WORK/$NAME" -c advice.detachedHead=false submodule --quiet update --init --depth 1
# Record exactly which commits these are, then drop the git metadata
( cd "$WORK/$NAME" && { echo "kmp-tor-resource $VERSION $(git rev-parse HEAD)"; git submodule status; } > SOURCE-COMMITS.txt )
find "$WORK/$NAME" -name .git -prune -exec rm -rf {} +
tar -C "$WORK" -czf "$OUT/$NAME-source.tar.gz" "$NAME"
( cd "$OUT" && shasum -a 256 "$NAME-source.tar.gz" )
