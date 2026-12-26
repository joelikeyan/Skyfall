# Android ARM64 Linux runtime

Skyfall starts PRoot as a separate executable. Gradle packages the four prebuilt files from `src/main/jniLibs/arm64-v8a`. The APK also carries this directory in `assets/linux/sources.zip`, excluding temporary build output. The Android package includes the project MIT notice and Apache 2.0 license in the top-level assets.

## Rebuild

On Linux use Android NDK r27c (27.2.12479018), Bash, GNU make, GNU awk as `awk`, binutils, sed and tar. From this directory, run the following with `ANDROID_NDK_HOME` set to the unpacked NDK directory.

```sh
./build.sh
```

From an extracted source package, run `bash build.sh /absolute/path/to/output`. Replace the four corresponding files before running the Android Gradle build. The loader and executable target 16 KB maximum page alignment. The generated files in `build/` are disposable.

The script and talloc configuration derive from [Buddy's native build](https://github.com/ghorbelhamdi/buddy-android/tree/cba0dd17642475e7bfee8787cf55423b043179d5/native) under Apache 2.0. Skyfall unpacks local sources into a fresh directory and omits unrelated native helpers.

| Component | Source | License |
| --- | --- | --- |
| PRoot and loader | [Termux tag v5.1.107.102](https://github.com/termux/proot/tree/v5.1.107.102) | proot-LICENSE.txt |
| libandroid-shmem | [Termux tag v0.7](https://github.com/termux/libandroid-shmem/tree/v0.7) | libandroid-shmem-LICENSE.txt |
| talloc | [2.5.0](https://www.samba.org/ftp/talloc/talloc-2.5.0.tar.gz), files used by this build | LGPL-3 and talloc-LICENSE.txt |

## Guest system

The asset `linux/alpine-minirootfs-3.24.2-aarch64.tgz` is the unchanged [official gzip archive](https://dl-cdn.alpinelinux.org/alpine/v3.24/releases/aarch64/alpine-minirootfs-3.24.2-aarch64.tar.gz). The .tgz suffix preserves its compressed bytes during Android packaging. Its SHA-256 is `9bf70a7f18ea44094cbb5f70c58f9af129c8214745743db0e68e5502cc2ce773`.

The `alpine` folder contains the applicable [Alpine 3.24.2 build recipes](https://github.com/alpinelinux/aports/tree/v3.24.2/main), patches and corresponding archives for Alpine base, keys, baselayout, apk-tools, BusyBox, ca-certificates, musl and pax-utils. From that directory run `sha512sum -c sources.sha512` against the checksums from the recipes. Extract the recipes and use Alpine's `abuild` with these distfiles. The image package inventory with exact revisions, licenses and maintainers is in `lib/apk/db/installed`. The GPLv2 text is in `proot-LICENSE.txt`. The remaining libraries include [OpenSSL 3.5.8](https://github.com/openssl/openssl/tree/openssl-3.5.8) and [zlib 1.3.2](https://github.com/madler/zlib/tree/v1.3.2).

The provider downloads in `assets/linux/install-cli.sh` are separate. When updating a version, verify the official artifact, refresh its digest, check the login and output flags and repeat the Android device checks in the phone guide.
