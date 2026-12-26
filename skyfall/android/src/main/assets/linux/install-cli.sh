#!/bin/bash
# Run from the root of a new, private Linux installation. Only the app selects $1.
# Use the published ARM64 artifacts, with no npm lifecycle scripts or remote shell installers.
set -euo pipefail
base="$PWD"
mkdir -p root/.local/bin tmp/skyfall-install
cd tmp/skyfall-install
download() {
    curl --proto '=https' --proto-redir '=https' --retry 2 -fsSL "$1" -o payload
    echo "$2  payload" | sha256sum -c -
}
case "$1" in
    codex)
        download https://registry.npmjs.org/@openai/codex/-/codex-0.180.0-linux-arm64.tgz \
            c023b0091a4ecbd300f3dccdda38c65b325149569afd3b23878a151ee6372c12
        executable=package/vendor/aarch64-unknown-linux-musl/bin/codex
        tar xzf payload "$executable"
        ;;
    opencode)
        download https://registry.npmjs.org/@opencode/cli-linux-arm64-musl/-/cli-linux-arm64-musl-2.6.7.tgz \
            0c06c11b7835f6d3f37f3c62b1cf6568f965830350ada1f687f265b0917744d7
        executable=package/bin/opencode
        tar xzf payload "$executable"
        ;;
    agy)
        # Google's Linux build requires glibc. Only this agent gets the additional loader.
        download https://ports.ubuntu.com/ubuntu-ports/pool/main/g/glibc/libc6_2.39-0ubuntu8_arm64.deb \
            04d7cb73e608b41713b63ef915577f7f5d75e95b1b33174e82e05687fdb6cfaf
        ar p payload data.tar.zst | zstd -dc | tar xf - ./usr/lib/aarch64-linux-gnu
        for file in ld-linux-aarch64.so.1 libc.so.6 libm.so.6 libpthread.so.0 libdl.so.2 libresolv.so.2 librt.so.1; do
            cp -L "usr/lib/aarch64-linux-gnu/$file" "$base/lib/$file"
        done
        download https://storage.googleapis.com/antigravity-public/antigravity-cli/1.6.4-4620199824064512/linux-arm/cli_linux_arm64.tar.gz \
            eeade1b2b4f13bb950c1eceea202ba3ed3476ddc09a356ee442c711293361564
        executable=antigravity
        tar xzf payload "$executable"
        ;;
    grok)
        download https://x.ai/cli/grok-1.0.116-linux-aarch64 \
            a6ca2d0d93579b4f035037e791e0c2079929a4c905ce61a6fe037ce82636f07c
        executable=payload
        ;;
    *) exit 2 ;;
esac
chmod 755 "$executable"
mv "$executable" "$base/root/.local/bin/$1"
