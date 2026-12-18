# Skyfall notices

Skyfall uses the two-window overlay design from [Freefall](https://github.com/colonelpanic8/freefall) by Ivan Malison. The Android window configuration adapts the MIT-licensed Freefall 0.12.8 implementation. See [LICENSE](LICENSE). The Skyfall modules implement their own local model and device controls. They do not include the supplied Offline Android Agent binary or any model weights.

Gradle wrapper, Kotlin standard library, kotlinx.coroutines, JetBrains annotations, Gson, Error Prone annotations and Java Native Access are used under the [Apache License 2.0](APACHE-2.0.txt). JNA is available under multiple licenses, including Apache 2.0. Original notices are retained in the distributed libraries.

The portable Windows download can include Eclipse Temurin 21 from [Eclipse Adoptium](https://adoptium.net/temurin/releases/?version=21). The runtime is distributed under its own terms. See the included runtime/legal directory, including the OpenJDK GPLv2 license with the Classpath Exception. The matching sources are available from [Adoptium's Temurin 21 releases](https://github.com/adoptium/temurin21-binaries/releases) for the version in runtime/release.
