#!/bin/sh
# Run from native/ so rustup uses Valet's pinned toolchain.
set -eu
rev=${1:?pass the full upstream commit SHA}
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
src="$tmp/tinyasr"
git init -q "$src"
git -C "$src" sparse-checkout set --no-cone /Cargo.toml /LICENSE /README.md /src/ /include/
git -C "$src" fetch -q --depth 1 --filter=blob:none https://github.com/dkaraush/tinyasr "$rev"
git -C "$src" checkout -q FETCH_HEAD
test "$(git -C "$src" rev-parse HEAD)" = "$rev"
cargo generate-lockfile --offline --manifest-path "$src/Cargo.toml"
archive="tinyasr-$(git -C "$src" rev-parse --short=12 HEAD).tar.gz"
# Keep the manifest at the archive root for both zig fetch and zig build.
COPYFILE_DISABLE=1 tar -czf "$archive" -C "$src" Cargo.toml Cargo.lock LICENSE README.md src include
zig fetch "$archive"
