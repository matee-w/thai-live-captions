# Thai Live Captions · คำบรรยายสดภาษาไทย

แอป Android ที่แปลงเสียงพูดภาษาไทยเป็นคำบรรยายตัวใหญ่แบบสด เพื่อให้คนหูหนวกตามบทสนทนาได้ รู้จำเสียงบนเครื่องทั้งหมด ไม่ส่งเสียงออกนอกเครื่องและไม่บันทึกเสียง

*Live Thai captions for deaf users. Speech recognition runs entirely on the device: audio is never uploaded or stored.*

ออกแบบโดย Matee Witawasiri

## ติดตั้ง

1. ดาวน์โหลด APK จาก [Releases](https://github.com/matee-w/thai-live-captions/releases)
2. เปิดไฟล์บนแท็บเล็ตแล้วอนุญาตให้ติดตั้ง หรือติดตั้งจากคอมพิวเตอร์:

   ```bash
   adb install -r thai-live-captions-v1.7.1.apk
   ```
3. เปิดแอป อนุญาตไมโครโฟน และดาวน์โหลดโมเดลครั้งแรก หลังจากนั้นใช้แบบออฟไลน์ได้

ต้องใช้ Android 10 ขึ้นไป แอปออกแบบมาสำหรับ Galaxy Tab S4 (RAM 4 GB) และใช้บนโทรศัพท์ได้

## ความสามารถ

- แตะเพื่อเริ่ม กดค้างเพื่อหยุด หรือให้หยุดเองเมื่อไม่มีเสียงพูด
- ปรับแบบอักษร ขนาด และสีหน้าจอได้ และแบ่งจอให้คนฝั่งตรงข้ามอ่านได้
- วิดเจ็ตบนหน้าจอหลักและปุ่มบนหน้าจอล็อก แตะเพื่อเปิดแอปและเริ่มคำบรรยาย
- เว้นวรรคและขึ้นบรรทัดใหม่ตามช่วงเงียบ
- เก็บประวัติเป็นข้อความ 30 วัน แชร์หรือบันทึกเป็น .txt ได้
- ภาษาของแอป: ไทยและอังกฤษ

## โมเดลรู้จำเสียง

| โมเดล | ดาวน์โหลด | เหมาะกับ |
|---|---|---|
| VISAI OpenSpeech (แนะนำ) | 267 MB | ไทยปนอังกฤษหรือจีน ขึ้นข้อความเร็ว |
| Paxa | 57 MB | ข้อความต่อเนื่อง ไฟล์เล็กที่สุด |
| OpenThai 2.1 Edge | 141 MB | รองรับเฉพาะภาษาไทย อัปเดตทุก 1 วินาที |

ผลทดสอบอยู่ใน [asr-bench/RESULTS.md](asr-bench/RESULTS.md) โมเดลฟังผิดได้ โดยเฉพาะในที่เสียงดัง จึงไม่ควรใช้แทนล่ามในเรื่องสำคัญ เช่น การแพทย์หรือกฎหมาย

## Build

ต้องมี JDK 17 และ Android SDK 34

```bash
cd thai-captions && ./gradlew assembleRelease
```

| โฟลเดอร์ | คืออะไร |
|---|---|
| [thai-captions](thai-captions) | แอปคำบรรยาย (Kotlin, Jetpack Compose, ONNX Runtime) |
| [asr-bench](asr-bench) | แอปทดสอบความเร็วและความแม่นของโมเดลบนเครื่องจริง |
| [DESIGN.md](DESIGN.md) | เอกสารออกแบบช่วงเริ่มต้น บางส่วนเปลี่ยนไปแล้ว |

## เครดิต

- Paxa PoopeyASR โดย Paxa Labs (CC-BY-SA-4.0) แปลงเป็น ONNX โดย PyThaiNLP
- OpenThai 2.1 ASR Edge โดย iApp Technology (OpenThai Community License 1.1)
- VISAI OpenSpeech Streaming โดย VISAI AI (CC-BY-SA-4.0) บีบอัดเป็น int8 โดย PyThaiNLP
- ฟอนต์ Sarabun, Noto Sans Thai Looped, Kanit, Prompt (SIL OFL 1.1)
- เสียงทดสอบจาก FLEURS โดย Google (CC-BY-4.0)
