# ASR Bench: speed and accuracy test for the captions app's models

Runs **Paxa**, **OpenThai 2.1 Edge** and **VISAI OpenSpeech** on the device itself, with the captions app's own recogniser code (copied from `../thai-captions` at build time).

## Use

1. Install the APK, open **ASR Bench** and tap **ทดสอบทั้ง 3 โมเดล**. The first run downloads 465 MB of models.
2. Leave the screen on until it says it is done (several minutes).
3. Tap **ส่งผล** to share the results. They are also saved in `Android/data/th.captions.bench/files/results.txt`.

Each model runs with 2 threads, 4 threads and all cores, then OpenThai once more on the GPU if the app's own test finds it faster than the CPU.

To test your own recordings, put 16-bit PCM `.wav` files in `Android/data/th.captions.bench/files/wav/`, with the correct text in a `.txt` of the same name if you want the error rate.

## Build

```bash
./gradlew assembleRelease
```

APK: `app/build/outputs/apk/release/app-release.apk` (arm64, signed with the debug key).

With adb, optionally choosing models (`--es models paxa,openthai-edge,visai`) and threads:

```bash
adb shell am start -n th.captions.bench/.MainActivity --es run all --es threads 4
```

## Reading the results

| Column | Meaning |
|---|---|
| Keeps up | RTF at most 0.7 and never more than 1.5 s behind |
| RTF | Computing time ÷ audio time. Lower is better |
| p95 / Worst ms | Time of one model step |
| Max lag s | How far a live session would have fallen behind |
| Text every s | Average time between changes of the text |
| CER % | Character error rate, without spaces and punctuation |
| PSS MB | Peak memory of the test app |

The built-in audio is six clips of clear read speech from FLEURS (Google, CC-BY-4.0), run as one session. It says nothing about noisy places. Model credits are in the [main README](../README.md).
