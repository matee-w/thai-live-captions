# คำบรรยายสด · Thai Live Captions for iPhone

The iPhone (and iPad) version of the Android app in `../thai-captions` (matching Android 1.9.3): offline live
Thai captions for a deaf user. It runs the same three speech models on ONNX Runtime with the same caption logic,
ported line by line from Kotlin to Swift. See `../DESIGN.md`.

## Build and install

You need a Mac with **Xcode 26 or later** and an Apple ID (a free one works for your own iPhone).

```bash
cd ios
scripts/fetch-onnxruntime.sh      # once: ONNX Runtime 1.32 for iOS, from Microsoft's NuGet package (checksum-verified)
open ThaiCaptions.xcodeproj
```

In Xcode, for both the **ThaiCaptions** and **ThaiCaptionsWidget** targets: *Signing & Capabilities* → choose
your **Team**. If Xcode says a bundle identifier is taken, change `th.captions.app` (and `th.captions.app.widget`)
to something of your own. Connect the iPhone, pick it as the run destination and press ▶. On the iPhone, the first
time: *Settings → General → VPN & Device Management* → trust your developer certificate, and turn on
*Developer Mode* if asked.

On first launch the app downloads the chosen model from Hugging Face: VISAI (recommended, 268 MB), Paxa (57 MB)
or OpenThai (141 MB). An interrupted download carries on where it stopped. After that the app never uses the
network. To skip the download, copy a `models/<name>` folder (`visai`, `paxa` or `openthai-edge`, with the files
listed in `ThaiCaptions/Core/Recognizer.swift`) into the app's Documents with Finder (iPhone → *Files* tab) or
the Files app, then reopen the app.

`ThaiCaptions.xcodeproj` is generated from `project.yml` with [XcodeGen](https://github.com/yonaskolb/XcodeGen).
Change `project.yml` and run `xcodegen generate` rather than editing project settings by hand.

## Same as Android

Everything in the Android feature list: the three models (VISAI OpenSpeech with previews between its 1.12 s
chunks, Paxa, OpenThai 2.1 Edge with re-decoding that slows down on a slow device), streaming captions with
provisional text in grey, separate capture and recognition threads with a lag warning, mic picker (built-in,
wired, USB, Bluetooth), split view with the top half turned 180°, text size, dark / high-contrast / light colours,
the four bundled caption fonts or your own .ttf/.otf, history kept 30 days with share and save as .txt, Thai or
English interface, tap anywhere to start and press and hold to stop, the coloured status bar with time and mic
level, auto-start, auto-stop after silence, pauses turned into spaces (0.5 s) and new lines (3 s) with the quiet
check that tells a pause from a long syllable, quick resume within 5 s, removal of the stop tap's stray "อะ",
Paxa's fix for quiet speech after a loud sound, rotation lock, the screen kept on while listening plus a set
time after, CPU cores (2, 4, 6 or all), grouped settings, and the version and release date in About.

## Different on iPhone

| | Android | iPhone |
|---|---|---|
| Noise suppression toggle | Android `NoiseSuppressor` | Apple voice processing (`setVoiceProcessingEnabled`) |
| GPU switch (OpenThai only) | NNAPI, checked against the CPU first | Core ML (Neural Engine or GPU), checked against the CPU the same way; compiled models are cached |
| One-tap start | Home screen widget, lock screen notification button | Home Screen and Lock Screen widget, Control Center / Lock Screen control (iOS 18), and a Siri / Shortcuts / Action button action. iOS has no lasting notifications |
| Widget language | the app's language | the phone's language (widgets can't read the app's settings without an App Group) |
| Default text size | 60 | 44 on iPhone, 60 on iPad (narrower screen) |
| Toolbar | text buttons on a tablet, scaled down on phones | icon buttons sized for a phone |
| Model files without downloading | `adb push` | copy into the app's Documents with Finder or Files |
| Lock portrait | either way up | upright only (iPhones don't run apps upside down) |

## Code

| Folder | What |
|---|---|
| `ThaiCaptions/Core` | Platform-free logic: pause formatting, quiet check, stop-tap noise, history, DSP, SentencePiece, and `CaptionPipeline` (the per-100 ms caption loop from Android's `CaptionEngine`) |
| `ThaiCaptions/ASR` | ONNX Runtime C API wrapper, `VisaiAsr`, `PaxaAsr`, `RedecodeAsr` (OpenThai), `Accelerator` (Core ML) |
| `ThaiCaptions/App` | SwiftUI screens, microphone capture (`AVAudioEngine`), settings, model download, fonts, the Siri/Shortcuts action |
| `ThaiCaptionsWidget` | The widget and the Control Center control |
| `Tests/CoreTests` | The Android unit tests, ported, plus pipeline tests |
| `Tools` | `transcribe` (runs a WAV through the real pipeline) and `snapshots` (renders screens at iPhone sizes) |

## Checking without Xcode

These use only the Command Line Tools, building for Mac Catalyst:

```bash
scripts/test.sh                       # 42 unit tests
scripts/check.sh app                  # tests, transcribe tool, and a type-check of the app and the widget
MODELS=/path/to/models WAV=clip.wav scripts/check.sh    # also transcribe a WAV with all three models
scripts/snapshots.sh                  # pictures of the main screens in .build/snapshots
```

Checked on an Intel Mac (Core i7-8750H, 4 threads) with two Thai text-to-speech clips: all three models produce
the spoken text (OpenThai added one extra word, "มี", on one clip), and a 1.5 s pause becomes spaces and a 3.5 s
pause a new line. Speed, as a fraction of real time: OpenThai 0.05, Paxa 0.09–0.11, VISAI 0.18–0.20. VISAI's
grey previews appear between its chunks as intended.

The Core ML check works as a safety net: on this Mac's GPU Core ML returns NaN for the OpenThai encoder, so the
check rejects it and the app stays on the CPU. Core ML on the CPU alone matches ONNX Runtime to within 0.00004%,
so the conversion itself is right. Whether an iPhone's Neural Engine passes the check is still to be seen.

**Not yet tried on a real iPhone:** the microphone path, Bluetooth and USB mics, the widget and control, Core ML on
the Neural Engine, and speed. Each model needs to run faster than real time with room to spare. The Galaxy Tab S4
managed that, and recent iPhones are much faster, but it is still to be measured.
