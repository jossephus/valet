.PHONY: build apk app models vendor-tinyasr test fmt lint

# Rust toolchain: the Nix devshell provides cargo via rustup. Outside it, point
# RUST_TOOLCHAIN at a toolchain dir (e.g. ~/.rustup/toolchains/1.98.1-aarch64-apple-darwin).
ifdef RUST_TOOLCHAIN
export PATH := $(RUST_TOOLCHAIN)/bin:$(PATH)
export RUSTC := $(RUST_TOOLCHAIN)/bin/rustc
endif

HF_MODELS := https://huggingface.co/TelegramMessenger/TinyASR/resolve/main/models
MODELS_DIR := android/app/src/main/assets/models
MODEL_FILES := am.tzf silero_vad.onnx tinypar.tpar
TINYASR_REPO := https://github.com/dkaraush/tinyasr.git
TINYASR_REV ?= c2e03f26442ab2e4b9e14c3919a85eede2f86d84
VENDOR_TMP := zig-src/.vendor-tmp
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

# Upstream commits every language model (~1.4 GB), so only the crate sources
# are vendored, via a blobless sparse checkout that never downloads models/.
vendor-tinyasr:
	rm -rf $(VENDOR_TMP)
	git init -q $(VENDOR_TMP)
	git -C $(VENDOR_TMP) remote add origin $(TINYASR_REPO)
	git -C $(VENDOR_TMP) sparse-checkout set --no-cone /src /include /Cargo.toml /LICENSE /README.md
	git -C $(VENDOR_TMP) fetch -q --depth 1 --filter=blob:none origin $(TINYASR_REV)
	git -C $(VENDOR_TMP) checkout -q FETCH_HEAD
	rm -rf zig-src/vendor/tinyasr/src zig-src/vendor/tinyasr/include
	cp -R $(VENDOR_TMP)/src $(VENDOR_TMP)/include $(VENDOR_TMP)/Cargo.toml $(VENDOR_TMP)/LICENSE $(VENDOR_TMP)/README.md zig-src/vendor/tinyasr/
	sed -i.bak 's/at commit [0-9a-f]*/at commit $(TINYASR_REV)/' zig-src/vendor/tinyasr/VENDORED.md
	rm -f zig-src/vendor/tinyasr/VENDORED.md.bak
	rm -rf $(VENDOR_TMP)

test:
	cd android && ./gradlew testDebugUnitTest

fmt:
	ktfmt --kotlinlang-style $(shell find $(KT_SRC) -name '*.kt')
	cd zig-src && zig build fmt

lint:
	ktlint --editorconfig=android/.editorconfig "android/app/src/**/*.kt" "android/**/*.gradle.kts"
