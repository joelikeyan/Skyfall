# Skyfall notices

The Android window configuration adapts the two-window overlay design in Freefall 0.12.8 by Ivan Malison, used under the MIT license. See [LICENSE](LICENSE). The Skyfall modules implement their own local model and device controls. They do not include the supplied Offline Android Agent binary or any model weights.

Gradle wrapper, Kotlin standard library, kotlinx.coroutines, JetBrains annotations, Gson, Error Prone annotations and Java Native Access are used under the [Apache License 2.0](APACHE-2.0.txt). JNA is available under multiple licenses, including Apache 2.0. Original notices are retained in the distributed libraries.

The portable Windows download can include Eclipse Temurin 21 from [Eclipse Adoptium](https://adoptium.net/temurin/releases/?version=21). The runtime is distributed under its own terms. See the included runtime/legal directory, including the OpenJDK GPLv2 license with the Classpath Exception. The matching sources are available from [Adoptium's Temurin 21 releases](https://github.com/adoptium/temurin21-binaries/releases) for the version in runtime/release.

## Android Linux components

The native build script and talloc configuration adapt [Buddy](https://github.com/ghorbelhamdi/buddy-android/tree/cba0dd17642475e7bfee8787cf55423b043179d5) by Hamdi Ghorbel and contributors, under [Apache 2.0](APACHE-2.0.txt). Skyfall builds only the standalone Linux components from archived sources. Buddy's Linux and account integration informed the independent Kotlin implementation.

PRoot 5.1.107.102 and its loader use GPL-2.0, talloc 2.5.0 uses LGPL-3.0-or-later and libandroid-shmem 0.7 uses BSD-3-Clause. Alpine Linux 3.24.2 includes packages under their respective licenses, including BusyBox and apk-tools under GPL-2.0, musl under MIT, OpenSSL under Apache 2.0, zlib under the zlib license and Mozilla certificate data under MPL 2.0. See Android's `runtime/README.md` for sources. The APK carries the source archives, notices and native build instructions in `assets/linux/sources.zip`.

Provider programs and additional packages are downloaded on request from their publishers. Each has its own terms.
