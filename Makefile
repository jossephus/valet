.PHONY: build apk app test fmt fmt-check lint archlint

# Rust toolchain: the Nix devshell provides cargo via rustup. Outside it, point
# RUST_TOOLCHAIN at a toolchain dir (e.g. ~/.rustup/toolchains/1.98.1-aarch64-apple-darwin).
ifdef RUST_TOOLCHAIN
export PATH := $(RUST_TOOLCHAIN)/bin:$(PATH)
export RUSTC := $(RUST_TOOLCHAIN)/bin/rustc
endif

KT_FILES := $(shell git ls-files --cached --others --exclude-standard -- 'android/app/src/*.kt' 'android/*.gradle.kts')

build:
	cd native && zig build -Doptimize=ReleaseFast -Dandroid-ndk="$${ANDROID_NDK_HOME:-$$ANDROID_NDK_ROOT}" jni

apk: build
	cd android && ./gradlew assembleDebug

app: apk
	cd android && ./gradlew installDebug
	adb shell am start -n com.jossephus.valet/.MainActivity

test:
	cd android && ./gradlew testDebugUnitTest

fmt:
	ktfmt --kotlinlang-style $(KT_FILES)
	cd native && zig build fmt

fmt-check:
	ktfmt --kotlinlang-style --dry-run --set-exit-if-changed $(KT_FILES)

lint: fmt-check archlint
	cd android && ./gradlew lintDebug

# Package layering for the Android app; the rules live in tools/archlint/archlint.zig.
archlint:
	zig test tools/archlint/archlint.zig
	zig run tools/archlint/archlint.zig -- android/app/src/main/java/com/jossephus/valet
