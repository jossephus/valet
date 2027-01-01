<h1><img src="docs/icon.svg" width="40" align="top" alt=""> Valet</h1>

<p>
  <img src="docs/screens/typing.png" width="200" alt="Typing ሰላም by spelling selam">
  <img src="docs/screens/dictation.png" width="200" alt="An Amharic poem dictated into a note">
  <img src="docs/screens/home.png" width="200" alt="Valet home screen">
  <img src="docs/screens/settings.png" width="200" alt="Valet settings">
</p>

Valet is an Amharic keyboard for Android. You can type the way a word sounds (`selam` → ሰላም),
or tap the logo and just talk.

Of the Amharic speech models I've tried, [TinyASR](https://github.com/dkaraush/tinyasr) has
been the best by a wide margin. It's small, fast, and runs entirely on the phone, so I built a
keyboard around it. Your voice never leaves your device.

## Install

Grab `valet-nightly.apk` from the
[**nightly** release](https://github.com/jossephus/valet/releases/tag/nightly).

## Build

```sh
nix develop   # or bring JDK 17+, Android SDK + NDK, Zig 0.17 and cargo yourself
make build    # native library (tinyasr + JNI bridge)
make app      # build, install and launch the debug APK
make test     # unit tests
make fmt      # format Kotlin, Gradle scripts and Zig
make lint     # check Kotlin formatting and run Android Lint
```

The model is Telegram's Amharic
[TinyASR model](https://huggingface.co/TelegramMessenger/TinyASR) (Apache-2.0); the app
downloads it on first run.
