# AndroidFlow

AndroidFlow is a Wispr Flow–style dictation app for Android. Tap the floating bubble, speak, and clean, formatted text appears in whatever text field you are using. It works beside Gboard: a floating bubble sits over any app, so you keep your usual keyboard and add voice.

Everything runs on the phone. Your audio and text never leave the device.

## How it works

```
mic
 → GTCRN noise removal (gentle strength)
 → Silero silence trimming
 → Parakeet TDT 0.6B v3 or Moonshine (speech to text)
 → rules
 → S1-mini by Superwhisper (cleanup and formatting)
 → optional small reformatter for custom styles (Qwen3 0.6B / Gemma 3 270M / Qwen3 1.7B)
 → guard
 → insert into the focused field
```

- **Noise removal and VAD.** GTCRN removes background noise at a gentle setting, so speech is not over-processed. Silero VAD trims silence before recognition.
- **Speech recognition.** Parakeet TDT 0.6B v3 is the accurate option. Moonshine is the lighter option for phones with less RAM.
- **Cleanup.** S1-mini by Superwhisper removes filler words, fixes punctuation, and applies formatting.
- **Custom styles.** An optional small language model rewrites the text into a chosen style. You can skip it and use the cleanup output directly.
- **Guard.** A final check on the text before it is inserted.

### Dictionary learning

When you correct a word after dictating, AndroidFlow records the correction and uses it next time. Names, jargon and house style are learned automatically. Nothing is uploaded; the dictionary stays on the phone.

## Models by phone RAM

The app downloads the model pack that fits your phone. Pick the row that matches your RAM.

| Phone RAM | Speech recognition | Cleanup | Style reformatter |
|---|---|---|---|
| 4 GB | Moonshine Tiny | S1-mini | none |
| 6 GB | Moonshine Base | S1-mini | Gemma 3 270M |
| 8 GB | Parakeet TDT 0.6B v3 | S1-mini | Qwen3 0.6B |
| 12 GB+ | Parakeet TDT 0.6B v3 | S1-mini | Qwen3 1.7B |

Models are downloaded once, over Wi-Fi recommended. The first run after install loads them into memory, which is slower than later uses.

## Privacy

- No audio or text leaves the phone.
- The only network use is downloading models from Hugging Face and GitHub. Every download is checked against a SHA-256 hash before it is used.

## Requirements

- Android 14 (API 34) or newer
- arm64 phone (`arm64-v8a`)
- Enough free storage for the model pack you choose

## Install

See **[docs/INSTALL.md](docs/INSTALL.md)** for step-by-step install instructions written for the phone, including the accessibility setting needed for the floating bubble.

## Building from source

You need JDK 21, the Android SDK with platform 36, NDK `29.0.14206865` and CMake `3.31.6`. The Gradle wrapper pins Gradle 8.14.3 and AGP 8.11.1.

```sh
# Release APK for arm64 phones
./gradlew assembleRelease -Pabis=arm64-v8a

# Kotlin-only build (skips the llama.cpp C++ build; much faster for UI and logic work)
./gradlew assembleDebug -PnoNative=true

# Unit tests for the shared core module
./gradlew :core:test
```

Release builds are signed from environment variables `ANDROIDFLOW_STORE_FILE`, `ANDROIDFLOW_STORE_PASSWORD`, `ANDROIDFLOW_KEY_ALIAS` and `ANDROIDFLOW_KEY_PASSWORD`, or from `signing/keystore.properties`. Without either, the release build falls back to the debug key, which cannot update a release-signed install.

The first configuration step downloads the sherpa-onnx AAR into `third_party/` and checks it against its SHA-256.

Continuous integration (`.github/workflows/build.yml`) runs the core tests, builds the APK, and publishes it as an artifact. Tags named `v*` also create a GitHub Release with the APK attached.

## Documentation

- [docs/plan.html](docs/plan.html): design and build plan
- [docs/INSTALL.md](docs/INSTALL.md): phone install guide and troubleshooting

## Credits and licences

AndroidFlow builds on these open models and libraries:

| Component | Use | Licence |
|---|---|---|
| Parakeet TDT 0.6B v3 (NVIDIA) | Speech recognition | CC-BY-4.0 |
| Moonshine (Useful Sensors) | Speech recognition | MIT |
| Silero VAD | Silence trimming | MIT |
| GTCRN | Noise removal | MIT |
| S1-mini by Superwhisper | Cleanup and formatting | Apache-2.0, with a naming clause: always called "S1-mini by Superwhisper" |
| Qwen3 (0.6B, 1.7B) | Style reformatter | Apache-2.0 |
| Gemma 3 270M (Google) | Style reformatter | Gemma Terms of Use |
| sherpa-onnx | Speech runtime | Apache-2.0 |
| llama.cpp | Language model runtime | MIT |

Model weights remain under their own licences; check each model card before redistributing.

AndroidFlow was inspired by the [Ultra Mac Dictation](https://github.com/NachikethReddyY/Ultra-Mac) module.
