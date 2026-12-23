# Test results

## Current models, Galaxy Tab S4 (SM-T835, Snapdragon 835, Android 10), 2026-12-23

ASR Bench 0.3, app version 1.5 (build 7). Six FLEURS clips run as one 61 s session.

| Model | Threads | RTF | p95 ms | Worst ms | Max lag s | Text every s | CER % | PSS MB | Load s |
|---|---|---|---|---|---|---|---|---|---|
| Paxa int8 | 2 | 0.49 | 343 | 359 | 0.4 | 0.77 | 4.4 | 247 | 0.7 |
| **Paxa int8** | **4** | **0.38** | 271 | 276 | 0.3 | 0.77 | 4.2 | 252 | 0.7 |
| Paxa int8 | 8 | 0.45 | 341 | 372 | 0.4 | 0.77 | 4.2 | 269 | 0.7 |
| OpenThai 2.1 Edge | 2 | 0.42 | 767 | 860 | 0.9 | 1.19 | 4.5 | 430 | 1.7 |
| **OpenThai 2.1 Edge** | **4** | **0.39** | 678 | 779 | 1.1 | 1.11 | 4.1 | 472 | 1.8 |
| OpenThai 2.1 Edge | 8 | 0.40 | 700 | 851 | 1.1 | 1.11 | 4.1 | 470 | 1.8 |
| VISAI OpenSpeech | 2 | 0.35 | 344 | 409 | 0.4 | 1.28 | 5.2 | 666 | 2.5 |
| **VISAI OpenSpeech** | **4** | **0.46** | 257 | 285 | 0.3 | 0.79 | 5.2 | 663 | 2.4 |
| VISAI OpenSpeech | 8 | 0.49 | 309 | 352 | 0.4 | 0.75 | 5.2 | 648 | 2.3 |

GPU (OpenThai encoder, 4 s of audio): 1587 ms, against 197 ms on the CPU. The app stays on the CPU.

- All three keep up at every thread count. Four threads is the best setting; all eight cores is no faster.
- VISAI's RTF is lower with 2 threads because it then shows text less often.
- The error rates are too close to rank the models on six clips of clear read speech.
- Not covered: noisy places, distant microphones, and heat in sessions longer than a minute.

## Same test on a server, 2026-12-23

**Not the tablet.** The same test code ran on a Linux x86 server, so the speeds don't carry over to the Tab S4. The error rates should be close. Six FLEURS clips run as one session.

| Model | Threads | RTF | p95 ms | Max lag s | Text every s | CER % |
|---|---|---|---|---|---|---|
| Paxa int8 | 2 | 0.09 | 78 | 0.1 | 0.77 | 4.4 |
| Paxa int8 | 4 | 0.17 | 141 | 0.2 | 0.77 | 4.4 |
| OpenThai 2.1 Edge | 2 | 0.12 | 195 | 0.2 | 1.11 | 3.9 |
| OpenThai 2.1 Edge | 4 | 0.14 | 206 | 0.3 | 1.11 | 3.9 |
| VISAI OpenSpeech | 2 | 0.24 | 82 | 0.1 | 0.54 | 5.2 |
| VISAI OpenSpeech | 4 | 0.20 | 68 | 0.1 | 0.54 | 5.2 |

Paxa had 11 % at first. It ignores sound more than 80 dB below the loudest so far, and the reference code remembers the loudest sound for the whole session, so quiet speech after a loud clip was garbled. The app now looks at the last two seconds only. On 20 clips (205 s) in four random orders, that brought Paxa from 8.1–10.0 % down to 6.8–6.9 %; clips run one at a time stay at 6.2 %. With only six clips here, small differences between the models mean little.

## First round, Galaxy Tab S4 (SM-T835, Snapdragon 835, Android 10), 2026-12-21

Clip: 8.2 s of clean Thai text-to-speech (macOS voice "Kanya"). Pass = RTF ≤ 0.5.

| Model | Threads | RTF | p95 / chunk | Peak memory (PSS) | Text |
|---|---|---|---|---|---|
| paxa-int8 | 1 | 0.596 ✗ | 483 ms / 640 | 197 MB | exact |
| **paxa-int8** | **2** | **0.359 ✓** | 289 ms / 640 | 231 MB | exact |
| **paxa-int8** | **4** | **0.262 ✓** | 208 ms / 640 | 226 MB | exact |
| paxa-int4 | 1 | 1.154 ✗ | 882 ms / 640 | 233 MB | exact |
| paxa-int4 | 2 | 0.638 ✗ | 487 ms / 640 | 180 MB | exact |
| paxa-int4 | 4 | 0.445 ✓ | 348 ms / 640 | 169 MB | exact |
| typhoon-int8 (re-decode) | 1 | 0.432 ✓ | 678 ms / 1040 | 189 MB | exact |
| typhoon-int8 (re-decode) | 2 | 0.300 ✓ | 467 ms / 1040 | 201 MB | exact |
| typhoon-int8 (re-decode) | 4 | 0.247 ✓ | 386 ms / 1040 | 196 MB | exact |

Typhoon has since been removed from the app.

Takeaways:
- **Paxa int8 passes at 2 and 4 threads.** At 4 threads one 640 ms chunk takes about 210 ms, leaving plenty of headroom.
- int4 is about 1.7× *slower* than int8 on this CPU, because the int4 operator isn't well optimized for ARM here. Drop int4.
- The clean text-to-speech clip is easy, so every model gets it exactly right. It proves the code works but says nothing about accuracy in noise. Café recordings are the next step.
