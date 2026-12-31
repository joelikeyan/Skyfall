# Skyfall Android 0.6.1 preview

The Android app opens a chat and coding workspace adapted from [Buddy](https://github.com/ghorbelhamdi/buddy-android/tree/18731f63598cdef629fd02f7fc4c6453637a2c76). The app ID is `io.github.joelikeyan.skyfall`. The Java namespace and launcher `app.buddy.assistant.MainActivity` retain upstream names for native integration. The original Kotlin quick tools remain for reference. For the independent Windows app, see [Windows 0.8.0](skyfall/windows-native/README.md).

## Local model

The preset checks the Ollama OpenAI-compatible model list at `http://172.18.112.1:11434/v1`, selects `skyfall-qwen3vl-iq4:latest` for OpenCode and can start its installer. This is a WSA-specific host address and a custom local model name. Verify the host before use. Other networks and physical phones will need their own reachable server and matching configuration in MainActivity.java, Providers.java and android/src/main/res/xml/network.xml. Installing tools requires internet access. Other agents can use third-party services.

The chat and coding tools can run commands in the app's Linux environment. Phone control is separate and uses Android permission flows. Review permission requests and the target of any action. The optional Buddy Engine, separate companion APKs and self-updater are excluded. Features that depend on Buddy's original identity or ports need separate testing.

## Prepare local build inputs

Use Windows PowerShell, JDK 21, Android SDK and Build Tools 35.0.0, the Android NDK for Windows, and the Gradle 8.11.1 wrapper. The app targets SDK 35 and requires Android 12 or newer. Start in `skyfall/`. Keep the input files in a local directory outside the repository. The staging script checks SHA-256 hashes and does not download files or contact a device.

| Voice input filename | Source |
| --- | --- |
| `vosk-android-0.3.75.aar` | [Vosk Android 0.3.75](https://repo.maven.apache.org/maven2/com/alphacephei/vosk-android/0.3.75/) |
| `jna-5.18.1.aar` | [JNA 5.18.1](https://repo.maven.apache.org/maven2/net/java/dev/jna/jna/5.18.1/) |
| `en.zip` | [Vosk small English US 0.15](https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip) saved as en.zip |

Set `$voice` to the directory holding the three inputs and `$ndk` to the NDK root. The ARM64 Alpine base and PRoot components are already in the original project. Supply the NDK to compile the three additional workspace helpers from source.

```powershell
.\android\Prepare-Runtime.ps1 -VoiceDirectory $voice -NdkPath $ndk
.\gradlew.bat :android:compileReleaseJavaWithJavac :core:test :android:testReleaseUnitTest --tests skyfall.AndroidTest
.\gradlew.bat :android:assembleRelease
```

The unsigned release requires your own signing setup. No key, personal settings, third-party APK, local model weights or precompiled Buddy helpers are included. See [notices](skyfall/NOTICE.md). The original upstream native build script is retained for reference and assumes Buddy's original directory structure.

## Optional x86_64 runtime

For the experimental WSA target, add `-X64Directory $x64` to the preparation command. Supply these four files in that directory. The Termux packages come from the [Termux main repository](https://packages.termux.dev/apt/termux-main/pool/main/). Package mirrors may retire older versions. Only use the matching inputs. The script uses Windows tar.exe to extract the required files.

| Local filename | Pinned input |
| --- | --- |
| `alpine.tgz` | [Alpine 3.24.2 x86_64 minirootfs](https://dl-cdn.alpinelinux.org/alpine/v3.24/releases/x86_64/) |
| `proot.deb` | `proot_5.1.107.107_x86_64.deb` |
| `libtalloc.deb` | `libtalloc_2.6.0_x86_64.deb` |
| `libandroid-shmem.deb` | `libandroid-shmem_0.7_x86_64.deb` |

This source preview is separate from the Windows release. Staging reproduced the eight local voice and x86_64 inputs. The offline Java and Kotlin compilation and 40 core and Android tests passed. The NDK helper build and end-to-end device operation remain unverified for this snapshot.
