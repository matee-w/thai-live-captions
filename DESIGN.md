# Thai Live Captions — Design Doc

_Status: agreed 2026-12-21 · personal, non-commercial project_

## 1. Goal

An Android app that shows **live Thai captions** so a deaf user can follow a one-on-one conversation in noisy places (cafés, shops). All speech recognition runs **on the device, fully offline**.

## 2. Target device

| | |
|---|---|
| Real device | **Samsung Galaxy Tab S4** (Snapdragon 835, 4 GB RAM, Android 10, 10.5" screen) |
| Minimum supported | Android 10 (API 29), 4 GB RAM |
| Layout | Tablet-first, landscape. Phone layout later |

## 3. Decisions

| Area | Decision | Why |
|---|---|---|
| ASR model (primary) | **Paxa PoopeyASR-50M**, streaming, int8 ONNX (~58 MB; int4 ~40 MB) | Best small streaming Thai model on the VISAI leaderboard: weighted CER 16.98 (streaming), meeting CER 16.8 close-mic / 45.8 far-mic |
| ASR model (fallback) | **Typhoon ASR Edge Streaming** (33M, ~47 MB) | Lighter and cheaper on CPU, but CER ~28 |
| Rejected | Whisper family (not truly streaming, slow, invents text in noise); Android built-in recognizers (no offline Thai on this device class); Pruksa-stream 619M (too heavy) | |
| Runtime | ONNX Runtime Android, custom feature extraction + streaming decode (sherpa-onnx does not support Paxa) | |
| Noise | Getting the mic close to the speaker matters most. **GTCRN** noise removal is a toggle, **off by default**, and stays only if it lowers CER on our test set. Android `NoiseSuppressor` and the `VOICE_RECOGNITION` audio source are A/B tested | Babble is speech; denoisers often raise ASR error |
| Voice detection | Silero VAD to pause recognition during silence | Saves CPU |
| Audio input | Built-in mic (tablet held toward the speaker), wired USB-C / 3.5 mm mic, or Bluetooth mic. The user picks the input in the app; wired is recommended | Close mic: ~17% CER vs ~46% far mic |
| Speakers | One stream of captions, no speaker labels in v1 | |
| Latency | Grey provisional text ≤ ~1 s, final text ≤ ~2 s | |
| Sessions | Under 5 minutes, app open in the foreground, screen kept on. No background service | |
| Caption UI | Large scrolling text; provisional words grey/italic, then replaced by final text; adjustable font size; dark/high-contrast; **split view** with one half flipped 180° for the speaker across the table | |
| History | Text-only transcripts saved on the device with timestamps; can be exported as .txt. No audio saved, nothing uploaded | |
| App language | Thai first, English as a second option | |
| Stack | Kotlin + Jetpack Compose; model downloaded on first run (not inside the APK) | |
| Licenses | Model weights CC-BY-SA-4.0. Fine for personal use; credit the models in an About screen | |

## 4. Accuracy target and evaluation

- Metric: **CER** (character error rate), because Thai has no spaces between words.
- Target: **CER ≤ 20%** with a close or external mic in a real café.
- Phone/tablet built-in mic at a distance: measured and reported, not pass/fail.
- Test set:
  - 30–60 min of our own café recordings, with Thai text typed out by hand
  - LOTUSDIS clips (meetings with overlapping talkers)
  - Gowajee clips
- Each model is run with noise removal on and off.

## 5. Fine-tuning (only if we miss the target, after v1)

Train with café noise mixed into the audio. Speech: LOTUSDIS, Porjai Central, Common Voice Thai, GigaSpeech2 Thai. Noise: DEMAND (café), MUSAN, WHAM!

## 6. Milestones

1. **Speed test app** (no caption UI)
   - Runs Paxa and Typhoon Edge on ONNX Runtime, on a WAV file and live from the mic.
   - Reports how fast each runs relative to real time (RTF), first-text and final-text delay, peak RAM, and the text it produced.
   - Pass: RTF ≤ 0.5 on the Tab S4 and final text within ~2 s.
2. **Choose the model** based on the Tab S4 numbers (Paxa unless it fails the pass criteria).
3. **Accuracy test**: record the café test set and measure CER, with and without noise removal and with each mic type.
4. **Caption app v1**: the UI, input picker, history and settings from section 3.
5. *(Optional)* Fine-tune if CER > 20%.

## 7. Open risks

- No published speed numbers on mobile CPUs. Milestone 1 settles this.
- Paxa uses an unusual syllable-based design. We must write its decoding ourselves and check that the output joins into readable Thai.
- The official Paxa repo makes you accept its terms on Hugging Face. The PyThaiNLP ONNX copy is a fallback.
- Bluetooth mic audio quality and delay vary a lot between devices.
