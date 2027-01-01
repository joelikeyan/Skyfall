# Skyfall notices

The independent native Windows app uses WPF, local Ollama and the Skyfall artwork. Its optional English speech bundle uses Vosk. See SPEECH-NOTICES.md in the Windows source. The Temurin and Kotlin desktop notes below concern the earlier Gradle desktop project.

Skyfall Android 0.6.2 integrates an adapted Android workspace from [Buddy 3.1.1](https://github.com/ghorbelhamdi/buddy-android/tree/18731f63598cdef629fd02f7fc4c6453637a2c76) by Hamdi Ghorbel and contributors, under Apache-2.0. See android/workspace/assets/Buddy-LICENSE.txt. Changes include Skyfall branding and resources, app identity, launcher, local service ports, appearance, default Ollama preset, API 35 notifications, a local English dictation path, direct chat, draft sharing and experimental x86_64 support. Internal protocol names and Java classes retain upstream identifiers. This is an independent build.

The local ARM64 prototype used three helper libraries from Buddy 3.1.0. This repository includes the corresponding 3.1.1 source under android/workspace/native for rebuilding the terminal, OpenCL compatibility and speech helpers. The optional Buddy Engine is excluded. Material Symbols are Apache-2.0. See android/workspace/assets/fonts and android/workspace/assets/third_party for the Geist, JLaTeXMath, sherpa-onnx and other upstream notices.

Android voice inputs are supplied separately. They include Vosk Android 0.3.75, the small US English 0.15 model from Alpha Cephei, and JNA 5.18.1. The optional x86_64 runtime uses the Termux builds of PRoot 5.1.107.107, talloc 2.6.0 and libandroid-shmem 0.7, and Alpine Linux 3.24.2. See [Android setup](../ANDROID-0.6.md) for exact inputs. Review their respective terms and source distribution obligations before redistributing a built package.

The Android window configuration adapts the two-window overlay design in Freefall 0.12.8 by Ivan Malison, used under the MIT license. See [LICENSE](LICENSE). The Skyfall modules implement their own local model and device controls. They do not include the supplied Offline Android Agent binary or any model weights.

Gradle wrapper, Kotlin standard library, kotlinx.coroutines, JetBrains annotations, Gson, Error Prone annotations and Java Native Access are used under the [Apache License 2.0](APACHE-2.0.txt). JNA is available under multiple licenses, including Apache 2.0. Original notices are retained in the distributed libraries.

The portable Windows download can include Eclipse Temurin 21 from [Eclipse Adoptium](https://adoptium.net/temurin/releases/?version=21). The runtime is distributed under its own terms. See the included runtime/legal directory, including the OpenJDK GPLv2 license with the Classpath Exception. The matching sources are available from [Adoptium's Temurin 21 releases](https://github.com/adoptium/temurin21-binaries/releases) for the version in runtime/release.

## Android Linux components

The native build script and talloc configuration adapt [Buddy](https://github.com/ghorbelhamdi/buddy-android/tree/cba0dd17642475e7bfee8787cf55423b043179d5) by Hamdi Ghorbel and contributors, under [Apache 2.0](APACHE-2.0.txt). Skyfall builds only the standalone Linux components from archived sources. Buddy's Linux and account integration informed the independent Kotlin implementation.

PRoot 5.1.107.102 and its loader use GPL-2.0, talloc 2.5.0 uses LGPL-3.0-or-later and libandroid-shmem 0.7 uses BSD-3-Clause. Alpine Linux 3.24.2 includes packages under their respective licenses, including BusyBox and apk-tools under GPL-2.0, musl under MIT, OpenSSL under Apache 2.0, zlib under the zlib license and Mozilla certificate data under MPL 2.0. See Android's `runtime/README.md` for sources. The APK carries the source archives, notices and native build instructions in `assets/linux/sources.zip`.

Provider programs and additional packages are downloaded on request from their publishers. Each has its own terms.
