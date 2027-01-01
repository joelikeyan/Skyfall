# Skyfall Android 0.6.2 preview

The launcher opens a chat and coding workspace adapted from [Buddy 3.1.1](https://github.com/ghorbelhamdi/buddy-android/tree/18731f63598cdef629fd02f7fc4c6453637a2c76). The Android app ID is `io.github.joelikeyan.skyfall`, version code 9. The Java namespace and launcher `app.buddy.assistant.MainActivity` retain upstream names for native integration. The original Kotlin quick tools remain for reference. [Skyfall for Windows](skyfall/windows-native/README.md) builds independently.

## Start with Local chat

1. In Chats choose **Local chat · Ollama**. This route works independently of the Linux tools, OpenCode setup, agent accounts and Android control permissions.
2. Check **Context**. Choose **Windows (WSA)** for the original host at `172.18.112.1:11434` or **This Android** for an existing service on `127.0.0.1:11434`. Set the installed Ollama model name. The preset is `skyfall-qwen3vl-iq4:latest`. Only use a host you trust. The WSA address is specific to one setup and can change.
3. Type a question or tap **Talk**, allow microphone access if you want dictation, and tap **Done**. Review the text and tap **Send**. Replies stream from the selected endpoint. **Stop** cancels the request and returns the prompt to your draft. **Voice** can read replies using an installed offline English TTS voice.
4. Use **Drafts** to open a UTF-8 text file or share the unsent message through Android’s share sheet. Review the destination. On Windows choose **Context → Import text…** or paste. Each app accepts up to 6,000 UTF-16 code units. Imported drafts always wait for Send.

Server and model choices are stored on the Android device. Context notes and the local conversation live in memory. Direct chat checks local model metadata and uses the Ollama chat API. It cannot interact with the screen, operate the phone, run commands or transfer approvals. A physical phone needs a reachable model server. The app does not package a Qwen runtime or model weights. Exposing a computer’s model server to the network is outside this setup.

## Coding and Android tools

The separate **OpenCode · Local Qwen** setup checks the Ollama OpenAI-compatible model list at `http://172.18.112.1:11434/v1`, configures the preset and can start the installer. Installing tools requires internet access. Other agents can use third-party services. OpenCode settings are separate from Local chat. For another host, review MainActivity.java, Providers.java and android/src/main/res/xml/network.xml.

The coding tools can run commands in the app’s Linux environment. Phone control uses Android permission flows. Review permission requests and the target of each action. The optional Buddy Engine, separate companion APKs and self-updater are excluded. Features that depend on Buddy’s original identity or ports need separate testing.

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
.\gradlew.bat :android:compileReleaseJavaWithJavac :core:test :android:testReleaseUnitTest --tests skyfall.AndroidTest --tests skyfall.DirectTest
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

## What was checked

The core suite passed 37 tests and the Android suite passed ten. These include offline stream parsing, cancellation and draft handling. Robolectric rendered the launcher and chat on two simulated screen sizes. The local 0.6.2 debug APK passed Android signature verification with the same certificate as the preceding 0.6.0 chat build. The repository excludes keys and generated APKs.

For that local APK the NDK was unavailable. Three ARM64 helper libraries for PTY, native speech and OpenCL were verified against the earlier Buddy 3.1.0 package. The APK has a partial x86_64 runtime and lacks x86_64 versions of those three helpers. The Gradle source build expects you to compile the helpers from source. Neither a clean NDK build nor a live device or WSA run was verified for this preview. Do not assume that all agent or phone controls work on either ABI.
