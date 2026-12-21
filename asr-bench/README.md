# ASR Bench — Thai streaming speed test (Milestone 1)

Measures whether **Paxa PoopeyASR-50M** (int8 / int4) and **Typhoon ASR Edge** (int8) keep up with live speech on the Galaxy Tab S4.

## 1. Build

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
./gradlew assembleRelease
```
APK: `app/build/outputs/apk/release/app-release.apk` (arm64, signed with the debug key).

## 2. Get the models (about 115 MB in total)

From Hugging Face (PyThaiNLP ONNX exports, CC-BY-SA-4.0):

```bash
mkdir -p models/paxa models/typhoon
P=https://huggingface.co/pythainlp/pythaiasr-paxa-poopeyasr-50m-onnx/resolve/main
for f in front.fp32.onnx pos.fp32.onnx cut.fp32.onnx frame_encoder.int8.onnx syllable_reader.int8.onnx frame_encoder.int4.onnx syllable_reader.int4.onnx config.json; do curl -L -o models/paxa/$f $P/$f; done
T=https://huggingface.co/pythainlp/pythaiasr-typhoon-asr-edge-streaming-onnx/resolve/main
for f in encoder.int8.onnx decoder_joint.int8.onnx tokenizer.model config.json; do curl -L -o models/typhoon/$f $T/$f; done
```

## 3. Install and copy files to the tablet

Turn on USB debugging on the Tab S4, connect it by USB, then:

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell mkdir -p /sdcard/Android/data/th.captions.bench/files
adb push models /sdcard/Android/data/th.captions.bench/files/
adb push wav /sdcard/Android/data/th.captions.bench/files/
```

`wav/` holds your test clips: **16-bit PCM .wav**, mono or stereo, any sample rate (resampled to 16 kHz). Use 30–60 s clips of Thai speech, both quiet and café.

## 4. Run

- **Run all**: every model × threads 1/2/4 × every WAV. Results appear in the log (you can select and copy the text).
- **Live mic**: speak and watch captions. On stop it reports RTF and **max backlog**. A backlog that keeps growing means the model can't keep up.

## Reading the results

| Metric | Pass |
|---|---|
| RTF (compute time ÷ audio time) | ≤ 0.5 |
| p95 time per chunk | less than the chunk length (640 ms Paxa, 1040 ms Typhoon) |
| Live max backlog | stays under about 1 s and doesn't grow |
| PSS memory | comfortably under about 1 GB |

Notes:
- **Typhoon Edge** is run as *re-decode pseudo-streaming*: every 1.04 s it re-encodes the whole current segment (up to 8 s). The ONNX export has no streaming caches, so this is a worst case for cost, not a fair estimate of what a cache-aware export would cost.
- Paxa's streaming logic is a line-by-line port of PyThaiNLP's `PaxaPoopeyStream`. Its text should match the reference Python output on the same WAV, which is worth checking once.

Model credits: Paxa PoopeyASR by Paxa Labs; Typhoon ASR by SCB 10X / Typhoon; ONNX exports by PyThaiNLP. All CC-BY-SA-4.0.
