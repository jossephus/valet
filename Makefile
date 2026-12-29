.PHONY: build apk app models test fmt lint

# Rust toolchain: the Nix devshell provides cargo via rustup. Outside it, point
# RUST_TOOLCHAIN at a toolchain dir (e.g. ~/.rustup/toolchains/1.98.1-aarch64-apple-darwin).
ifdef RUST_TOOLCHAIN
export PATH := $(RUST_TOOLCHAIN)/bin:$(PATH)
export RUSTC := $(RUST_TOOLCHAIN)/bin/rustc
endif

HF_MODELS := https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models
MODELS_DIR := android/app/src/main/assets/models
MODEL_FILES := am.tzf silero_vad.onnx tinypar.tpar
KT_SRC := android/app/src

build:
	cd zig-src && zig build -Doptimize=ReleaseFast -Dandroid-ndk="$${ANDROID_NDK_HOME:-$$ANDROID_NDK_ROOT}" jni

apk: build models
	cd android && ./gradlew assembleDebug

app: apk
	cd android && ./gradlew installDebug
	adb shell am start -n com.jossephus.valet/.MainActivity

# Models are never committed: fetch the .gz files from Hugging Face and unpack
# them (tinyasr needs them uncompressed) into the APK's assets.
models: $(addprefix $(MODELS_DIR)/,$(MODEL_FILES))

$(MODELS_DIR)/%:
	@mkdir -p $(MODELS_DIR)
	curl -fL --retry 3 -o "$@.gz.part" "$(HF_MODELS)/$*.gz"
	gunzip -c "$@.gz.part" > "$@.part"
	mv "$@.part" "$@"
	rm -f "$@.gz.part"

test:
	cd android && ./gradlew testDebugUnitTest

fmt:
	ktfmt --kotlinlang-style $(shell find $(KT_SRC) -name '*.kt')
	cd zig-src && zig build fmt

lint:
	ktlint --editorconfig=android/.editorconfig "android/app/src/**/*.kt" "android/**/*.gradle.kts"
