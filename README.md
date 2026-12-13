# ForgeAI Studio

**ForgeAI Studio** is an on-device Agentic AI Android App & Game Builder written in Kotlin and Jetpack Compose. It compiles real Java + XML + HTML5/WebGL Android projects directly on your phone into installable v1/v2/v3-signed APKs without needing Gradle or a laptop at runtime, paired with a real-time isolated sandbox preview, a zero-token static Feature & UI analyzer, and a token-efficient tool-using AI agent.

## Architecture Overview

1. **On-Device APK Compiler (`:compiler` process, `largeHeap=true`)**
   - **`Aapt2Runner`**: Executes static `libaapt2.so` from `nativeLibraryDir` (compliant with Android 10+ W^X security) with incremental `.flat` caching and resource linking (`R.java` + `resources.ap_`).
   - **`EcjRunner`**: Runs `org.eclipse.jdt:ecj` programmatically in-process against `android.jar` (Java 11 source/target).
   - **`D8Runner`**: Runs `com.android.tools:r8` (`D8`) programmatically (`minSdk = 26`) to emit `classes.dex`.
   - **`ApkPackagerAndSigner`**: Packages `resources.ap_` + `classes.dex` + `assets/` with `resources.arsc` stored **uncompressed and 4-byte aligned** (Android 11+ requirement), then signs with `com.android.tools.build:apksig` (`v1 + v2 + v3`).
   - **`AiDebugBridge`**: Automatically injected on debug/sandbox builds to capture structured uncaught crashes and stripped on Release APK exports.

2. **3-Speed Live Preview Sandbox (`:sandbox` process)**
   - **WebView Hot-Reload (<100ms)**: Serves `assets/www/` via `WebViewAssetLoader` with `@JavascriptInterface` bridge.
   - **XML/Resource Hot-Reload (<250ms)**: Inflates layout XML previews immediately without recompiling Java.
   - **Fast Sandbox DEX Hot-Reload (~1-2.5s)**: Runs incremental ECJ + D8 + AAPT2 link (skipping APK zip/sign) and loads `classes.dex` + `resources.ap_` via `DexClassLoader` and custom `AssetManager`/`Resources`.
   - **Tap-to-Inspect & Crash Boundary**: Interactive widget bounds inspector with `"Ask AI to Edit This Element"`, view-tree overlap/clipping linter, `PixelCopy` 512px WebP capture, and isolated crash recovery overlay.

3. **Real-Time Blueprint Analyzer & Token-Efficient AI Agent**
   - `BlueprintAnalyzer` parses Manifest, layouts, widget wiring (`LINKED`, `UNWIRED_ONCLICK`, `MISSING_ID`), colors, assets, and game systems locally on every file edit (`0` AI tokens).
   - Supports **Google Gemini** (with Free-Tier model recommender, RPM pacer, and HTTP 429 live countdown), **Anthropic Claude**, **OpenRouter**, and **OpenAI-Compatible** endpoints.
   - Enforces pre-turn checkpoints with 1-tap rollback, fuzzy `PatchEngine` (no full-file overwrites), ephemeral history pruning, rolling memory summary, and Safe Auto-Fix loop guards (max 3 attempts + duplicate error fingerprint escalation).

## Building with GitHub Actions

This repository includes `.github/workflows/build-apk.yml` which automatically:
1. Installs JDK 17 and Android SDK 34 (`platforms;android-34`).
2. Copies `$ANDROID_HOME/platforms/android-34/android.jar` into `app/src/main/assets/sdk/android.jar`.
3. Downloads the ARM64 and ARMv7 static `aapt2` binaries from `ReVanced/aapt2` into `app/src/main/jniLibs/{arm64-v8a,armeabi-v7a}/libaapt2.so`.
4. Builds `app/build/outputs/apk/debug/app-debug.apk` with Gradle 8.9 and uploads it as a GitHub Actions artifact.

Simply push this project to GitHub and trigger the **Build ForgeAI Studio APK** workflow under the **Actions** tab.
