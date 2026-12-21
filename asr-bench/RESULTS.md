# Speed test results — Galaxy Tab S4 (SM-T835, Snapdragon 835, Android 10), 2026-12-21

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

Takeaways:
- **Paxa int8 passes at 2 and 4 threads.** At 4 threads one 640 ms chunk takes about 210 ms, leaving plenty of headroom.
- int4 is about 1.7× *slower* than int8 on this CPU, because the int4 operator isn't well optimized for ARM here. Drop int4.
- The clean text-to-speech clip is easy, so every model gets it exactly right. It proves the code works but says nothing about accuracy in noise. Café recordings are the next step.
