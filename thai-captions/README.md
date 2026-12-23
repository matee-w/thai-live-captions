# คำบรรยายสด · Thai Live Captions (v1)

Offline live Thai captions for a deaf user, built for the Galaxy Tab S4. Speech recognition uses
**Paxa PoopeyASR-50M int8** (streaming, 640 ms chunks) on ONNX Runtime. See `../DESIGN.md`.

## Build and install

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

On first launch the app downloads the model (about 57 MB) from Hugging Face. After that it never uses the network.
To skip the download, push the files with adb before first launch:

```bash
adb push ../asr-bench/models/paxa /sdcard/Android/data/th.captions.app/files/models/
```

## What's in v1

| Feature | Where |
|---|---|
| Streaming captions: final text in white, provisional syllables in grey italics | `asr/PaxaAsr.kt`, `ui/CaptionScreen.kt` |
| Separate mic-capture and recognition threads, with a lag warning above 1.5 s | `audio/CaptionEngine.kt` |
| Mic picker: built-in, wired, USB, Bluetooth | `audio/AudioInputs.kt` |
| Split view: the top half is rotated 180° for the speaker across the table | `ui/CaptionScreen.kt` |
| Text size (A−/A+ and slider), dark / high-contrast / light themes, screen kept on | `ui/SettingsScreen.kt` |
| Transcripts saved on the device as text only; share or save as .txt; delete one or all; kept for 30 days, then deleted automatically | `data/History.kt`, `ui/HistoryScreen.kt` |
| Thai interface by default, English option | `res/values`, `res/values-en` |
| Android noise suppression toggle (off by default) for A/B testing | Settings |
| Model setup: imported from adb or downloaded once, sizes checked | `data/ModelManager.kt` |
| Three models, chosen in Settings: **Paxa int8** (default), **OpenThai 2.1 Edge** (141 MB) and **VISAI OpenSpeech Streaming** (268 MB, also English and Chinese, reads 1.12 s at a time and shows a preview in between, as often as the device can). OpenThai re-decodes every 1.04 s, or less often on a slow device | `asr/Recognizer.kt`, `asr/PaxaAsr.kt`, `asr/RedecodeAsr.kt`, `asr/VisaiAsr.kt` |
| Tap anywhere to start, press and hold anywhere to stop (a stray tap while running only shows the hint). A coloured status bar (inside the toolbar in landscape) shows listening / loading / stopped / error, elapsed time, a mic level meter and why it stopped; optional auto-start when the app opens | `ui/CaptionScreen.kt`, `MainActivity.kt` |
| CPU cores (2, 4, 6 or all) and an optional GPU switch. The GPU (through NNAPI) is used only for OpenThai, and only if a test on the device shows it is faster than the CPU and gives the same result | `asr/Accelerator.kt` |
| Caption font: system, Sarabun, Noto Sans Thai Looped, Kanit, Prompt (bundled, SIL OFL 1.1), or import your own .ttf/.otf | `ui/Fonts.kt`, `data/FontStore.kt`, `res/font/`, `assets/licenses/` |
| Auto-stop when no new words appear for 5/10/20/30 s (default 10; can be turned off) | `audio/CaptionEngine.kt` |
| Pauses shape the text: 0.5 s without new words adds a space (two at most), 3 s starts a new line; both times can be changed or turned off in Settings | `audio/PauseFormatter.kt` |
| Starting again within 5 s of stopping keeps the text on screen and continues the same transcript | `audio/CaptionEngine.kt` |
| The sound of the finger that stops captions is not shown as a stray "อะ" | `audio/StopNoise.kt` |
| Rotation lock button in the toolbar: holds the current orientation, tap again to release (same setting as in Settings) | `ui/CaptionScreen.kt` |
| Portrait and landscape; rotation follows the tablet's own setting, or is locked to landscape or portrait | `ui/AppRoot.kt` |
| Default text size 60 | `data/Settings.kt` |
| App icon: speech bubble with caption lines | `res/drawable/ic_launcher_*.xml` |

## Not in v1 yet
- GTCRN noise-removal toggle. It's off by default in the design anyway, and only worth adding if café tests show it helps.
- Silero VAD silence skipping. Sessions are under 5 minutes, so the CPU saving isn't needed yet.
