.PHONY: build apk app test fmt lint

# Rust toolchain: the Nix devshell provides cargo via rustup. Outside it, point
# RUST_TOOLCHAIN at a toolchain dir (e.g. ~/.rustup/toolchains/1.98.1-aarch64-apple-darwin).
ifdef RUST_TOOLCHAIN
export PATH := $(RUST_TOOLCHAIN)/bin:$(PATH)
export RUSTC := $(RUST_TOOLCHAIN)/bin/rustc
endif

KT_SRC := android/app/src

build:
	cd zig-src && zig build -Doptimize=ReleaseFast -Dandroid-ndk="$${ANDROID_NDK_HOME:-$$ANDROID_NDK_ROOT}" jni

apk: build
	cd android && ./gradlew assembleDebug

app: apk
	cd android && ./gradlew installDebug
	adb shell am start -n com.jossephus.valet/.MainActivity

test:
	cd android && ./gradlew testDebugUnitTest

fmt:
	ktfmt --kotlinlang-style $(shell find $(KT_SRC) -name '*.kt')
	cd zig-src && zig build fmt

lint:
	ktlint --editorconfig=android/.editorconfig "android/app/src/**/*.kt" "android/**/*.gradle.kts"
