# valet

An Android keyboard (input method) for **Amharic voice typing that runs entirely on the
device**. Tap 🎤 and speak: words appear live as composing text and are committed as the
recognizer finalizes them. No audio leaves the phone.

Recognition is [TinyASR](https://github.com/dkaraush/tinyasr) (Apache-2.0) with Telegram's
Amharic model from [`TelegramMessenger/TinyASR`](https://huggingface.co/TelegramMessenger/TinyASR).

## Layout

Structured like [chuchu](https://github.com/jossephus/chuchu):

```
flake.nix, devshell.nix   Nix dev shell: JDK, Android SDK/NDK, Zig 0.17, rustup
Makefile                  build / models / apk / app / test
zig-src/
  build.zig               builds tinyasr with cargo, links it into libvalet_jni.so (arm64)
  src/bridge/             JNI bridge (valet_asr.zig), tinyasr externs, version script
  tinyasr/                staticlib wrapper crate; tinyasr is a git dependency pinned by rev
android/                  Gradle KTS app, Jetpack Compose
  app/src/main/java/com/jossephus/valet/
    service/asr/          NativeAsrBridge, AsrEngine (model + ASR thread), Dictation (mic → tinyasr)
    service/ime/          ValetInputMethodService, DictationComposer (events → editor edits)
    ui/keyboard/          Compose keyboard view
    ui/screens/Dictation/ in-app test screen (live text + speed)
    ui/permission/        mic permission activity for the keyboard
```

## Install

Every push to `main` publishes a signed arm64 APK as the rolling
[**nightly** prerelease](https://github.com/jossephus/valet/releases/tag/nightly):
open that page on your phone, download `valet-nightly.apk`, and install it
(allow installs from your browser when asked). Nightlies are signed with the
same key, so each one installs over the last.

`v*.*.*` tags produce a draft release; the **Branch build** workflow
(`gh workflow run branch-build.yml --ref <branch>`) builds any branch as a run artifact.

## Build

```sh
nix develop            # or provide JDK 17+, Android SDK + NDK, Zig 0.17 and cargo yourself
make build             # zig-src → android/app/src/main/jniLibs/arm64-v8a/libvalet_jni.so
make models            # download + gunzip the Amharic, VAD and paragraph models into assets
make app               # assemble, install and launch the debug APK
make test              # JVM unit tests
```

Outside Nix, set `ANDROID_NDK_HOME` and, if `cargo` isn't on PATH, point the Makefile at a
toolchain: `make build RUST_TOOLCHAIN=~/.rustup/toolchains/1.98.1-aarch64-apple-darwin`
(it needs the `aarch64-linux-android` target installed).

The first build clones tinyasr into `~/.cargo/git` (~2 GB, because upstream commits its
models); later builds reuse it.

Targets arm64-v8a only, minSdk 26.

## Using the keyboard

1. Open Valet and tap **Enable Valet**, then turn on "Valet voice keyboard".
2. Tap **Switch to Valet** (or use the keyboard switcher in any app).
3. The keyboard is a regular QWERTY layout with the Valet logo at the top right:
   - **Tap the logo** to dictate Amharic; it stops when the sentence ends, or on a second tap.
   - **Hold the logo** to talk, and let go to stop.
   The first time, Valet asks for microphone access in a small dialog.

Long-press a top-row letter for its number, long-press space to pick another keyboard, and
**Valet menu** has "Next keyboard", "Choose keyboard" and "Open Valet".
