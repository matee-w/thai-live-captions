import Foundation

/// The app's text in Thai (default) or English, chosen inside the app like on Android.
struct Strings {
    let thai: Bool
    private func t(_ th: String, _ en: String) -> String { thai ? th : en }

    var locale: Locale { Locale(identifier: thai ? "th_TH" : "en_US") }

    var appName: String { t("คำบรรยายสด", "Live Captions") }
    var start: String { t("เริ่ม", "Start") }
    var stop: String { t("หยุด", "Stop") }
    var loading: String { t("กำลังโหลด…", "Loading…") }
    var stopping: String { t("กำลังหยุด…", "Stopping…") }
    var hintListening: String { t("กำลังฟัง…", "Listening…") }
    func lagWarning(_ sec: Double) -> String { t(String(format: "ช้ากว่าเสียงพูด %.1f วินาที", sec), String(format: "Running %.1f s behind", sec)) }
    var micDefault: String { t("ไมค์ในเครื่อง (ค่าเริ่มต้น)", "Built-in mic (default)") }
    var micBuiltin: String { t("ไมค์ในเครื่อง", "Built-in mic") }
    var micWired: String { t("ไมค์แบบสาย", "Wired mic") }
    var micUsb: String { t("ไมค์ USB", "USB mic") }
    var micBluetooth: String { t("ไมค์บลูทูธ", "Bluetooth mic") }
    var micTip: String { t("ไมค์ที่อยู่ใกล้ผู้พูดช่วยให้แม่นยำขึ้นมาก ไมค์แบบสายดีที่สุด", "A mic close to the speaker greatly improves accuracy. Wired is best.") }
    var splitView: String { t("แบ่งจอ", "Split view") }
    var history: String { t("ประวัติ", "History") }
    var settings: String { t("ตั้งค่า", "Settings") }
    var clear: String { t("ล้างจอ", "Clear screen") }
    var back: String { t("กลับ", "Back") }
    var done: String { t("เสร็จ", "Done") }
    var fontSize: String { t("ขนาดตัวอักษร", "Text size") }
    var theme: String { t("สีหน้าจอ", "Colors") }
    var themeDark: String { t("มืด", "Dark") }
    var themeHC: String { t("คอนทราสต์สูง", "High contrast") }
    var themeLight: String { t("สว่าง", "Light") }
    var language: String { t("ภาษาของแอป", "App language") }
    var voiceProcessing: String { t("ลดเสียงรบกวนของ iOS", "iOS voice processing") }
    var voiceProcessingDesc: String { t("ลองเปิดและปิดเพื่อดูว่าช่วยในที่เสียงดังหรือไม่", "Try it on and off to see whether it helps in noisy places") }
    var threads: String { t("จำนวนแกนประมวลผล", "CPU threads") }
    var threadsDesc: String { t("แนะนำ 4 แกน ใช้ทั้งหมดอาจเร็วขึ้นหรือช้าลงแล้วแต่เครื่อง และใช้แบตเตอรี่มากขึ้น", "4 is recommended. All cores may be faster or slower depending on the device, and use more battery") }
    func threadsAll(_ n: Int) -> String { t("ทั้งหมด (\(n))", "All (\(n))") }
    var about: String { t("เกี่ยวกับ", "About") }
    var aboutText: String {
        t("รู้จำเสียงภาษาไทยบนเครื่องทั้งหมด ไม่ส่งข้อมูลออกนอกเครื่อง และไม่บันทึกเสียง\n\nโมเดล: Paxa PoopeyASR โดย Paxa Labs (CC-BY-SA-4.0, แปลงเป็น ONNX โดย PyThaiNLP) · OpenThai 2.1 ASR Edge โดย iApp Technology (OpenThai Community License 1.1) · VISAI OpenSpeech Streaming โดย VISAI AI (CC-BY-SA-4.0, บีบอัดเป็น int8 โดย PyThaiNLP) · ONNX Runtime (MIT) · ฟอนต์ Sarabun, Noto Sans Thai Looped, Kanit, Prompt (SIL OFL 1.1)",
          "All Thai speech recognition runs on this device. Nothing is sent anywhere and no audio is saved.\n\nModels: Paxa PoopeyASR by Paxa Labs (CC-BY-SA-4.0, ONNX export by PyThaiNLP) · OpenThai 2.1 ASR Edge by iApp Technology (OpenThai Community License 1.1) · VISAI OpenSpeech Streaming by VISAI AI (CC-BY-SA-4.0, int8 version by PyThaiNLP) · ONNX Runtime (MIT) · Fonts: Sarabun, Noto Sans Thai Looped, Kanit, Prompt (SIL OFL 1.1)")
    }
    func designedBy(_ name: String) -> String { t("ผู้ออกแบบ: \(name)", "Designed by \(name)") }
    var historyEmpty: String { t("ยังไม่มีบันทึก", "No saved captions yet") }
    var share: String { t("แชร์", "Share") }
    var saveTxt: String { t("บันทึกเป็น .txt", "Save as .txt") }
    var delete: String { t("ลบ", "Delete") }
    var deleteConfirm: String { t("ลบบันทึกนี้หรือไม่", "Delete this transcript?") }
    var cancel: String { t("ยกเลิก", "Cancel") }
    var setupTitle: String { t("ตั้งค่าครั้งแรก", "First-time setup") }
    func setupBody(_ model: String, _ mb: Int) -> String {
        t("แอปต้องดาวน์โหลดโมเดล \(model) (ประมาณ \(mb) MB) เพียงครั้งเดียว หลังจากนั้นทำงานแบบออฟไลน์ทั้งหมด",
          "The app needs to download the \(model) model (about \(mb) MB) once. After that everything runs offline.")
    }
    func setupImportHint(_ id: ModelId) -> String {
        t("หรือคัดลอกโฟลเดอร์ models/\(id.dirName) ไปไว้ในแอปนี้ผ่าน Finder หรือแอปไฟล์ แล้วเปิดแอปใหม่",
          "Or copy a models/\(id.dirName) folder into this app with Finder or the Files app, then reopen the app.")
    }
    var download: String { t("ดาวน์โหลด", "Download") }
    func downloading(_ pct: Int) -> String { t("กำลังดาวน์โหลด \(pct)%", "Downloading \(pct)%") }
    func downloadFailed(_ why: String) -> String { t("ดาวน์โหลดไม่สำเร็จ: \(why)", "Download failed: \(why)") }
    var retry: String { t("ลองอีกครั้ง", "Try again") }
    var micPermission: String { t("ต้องอนุญาตให้ใช้ไมโครโฟนเพื่อแสดงคำบรรยาย", "Microphone permission is needed to show captions") }
    var openSettings: String { t("เปิดการตั้งค่า iOS", "Open iOS Settings") }
    func error(_ why: String) -> String { t("เกิดข้อผิดพลาด: \(why)", "Error: \(why)") }
    var saved: String { t("บันทึกแล้ว", "Saved") }
    func autoStopped(_ sec: Int) -> String { t("หยุดอัตโนมัติ: ไม่มีเสียงพูด \(sec) วินาที", "Stopped automatically: no speech for \(sec) s") }
    var autoStoppedShort: String { t("หยุดอัตโนมัติ", "Auto-stopped") }
    var model: String { t("โมเดลรู้จำเสียง", "Speech model") }
    var modelDesc: String {
        t("VISAI: ใช้กับไทยปนอังกฤษหรือจีนได้ ขึ้นข้อความเร็ว คำล่าสุดอาจเปลี่ยนได้เล็กน้อย\nPaxa: ข้อความต่อเนื่องและไฟล์เล็กที่สุด\nOpenThai: รองรับเฉพาะภาษาไทย อัปเดตทุก 1 วินาที",
          "VISAI: also handles Thai mixed with English or Chinese; text comes quickly, and the latest words may still change slightly\nPaxa: the smoothest, and the smallest download\nOpenThai: Thai only, updates every 1 s")
    }
    func modelName(_ id: ModelId) -> String {
        switch id {
        case .visai: return t("VISAI OpenSpeech (แนะนำ)", "VISAI OpenSpeech (recommended)")
        case .paxaInt8: return "Paxa"
        case .openthaiEdge: return "OpenThai 2.1 Edge"
        }
    }
    func needsDownload(_ mb: Int) -> String { t("ต้องดาวน์โหลด \(mb) MB", "\(mb) MB download") }
    var autoStop: String { t("หยุดอัตโนมัติเมื่อไม่มีเสียงพูด", "Auto-stop when nobody speaks") }
    var autoStopDesc: String { t("หยุดเมื่อไม่มีคำใหม่ตามเวลาที่กำหนด", "Stops when no new words appear for this long") }
    var off: String { t("ปิด", "Off") }
    func seconds(_ n: Int) -> String { t("\(n) วินาที", "\(n) s") }
    func secondsText(_ n: String) -> String { t("\(n) วินาที", "\(n) s") }
    func minutes(_ n: Int) -> String { t("\(n) นาที", "\(n) min") }
    var autoStart: String { t("เริ่มอัตโนมัติเมื่อเปิดแอป", "Start automatically when the app opens") }
    var autoStartDesc: String { t("เริ่มแสดงคำบรรยายทันทีโดยไม่ต้องกดปุ่ม", "Captions start right away, no button needed") }
    var orientation: String { t("การหมุนหน้าจอ", "Screen rotation") }
    var orientationDesc: String { t("อัตโนมัติจะทำตามการล็อกการหมุนของเครื่อง", "Auto follows the device's own rotation lock") }
    var orientationAuto: String { t("อัตโนมัติ", "Auto") }
    var orientationLandscape: String { t("ล็อกแนวนอน", "Lock landscape") }
    var orientationPortrait: String { t("ล็อกแนวตั้ง", "Lock portrait") }
    var tapAnywhere: String { t("แตะที่ใดก็ได้เพื่อเริ่ม", "Tap anywhere to start") }
    var captionFont: String { t("แบบอักษรคำบรรยาย", "Caption font") }
    var captionFontDesc: String { t("แบบมีหัว (Noto) อ่านง่ายสำหรับผู้ที่คุ้นกับตัวพิมพ์แบบดั้งเดิม", "The looped Noto font is easier for readers used to traditional Thai print") }
    var fontSystem: String { t("ค่าเริ่มต้นของระบบ", "System default") }
    var fontSarabun: String { t("สารบรรณ", "Sarabun") }
    var fontNotoLooped: String { t("Noto แบบมีหัว", "Noto Looped") }
    var fontKanit: String { "Kanit" }
    var fontPrompt: String { "Prompt" }
    var fontImport: String { t("เลือกไฟล์ฟอนต์…", "Choose font file…") }
    var fontImportFailed: String { t("เปิดไฟล์นี้เป็นฟอนต์ไม่ได้ ลองไฟล์ .ttf หรือ .otf", "That file isn’t a usable font. Try a .ttf or .otf file.") }
    var fontPreview: String { "สวัสดีครับ วันนี้อากาศดี 123" }
    var statusListening: String { t("กำลังฟัง", "Listening") }
    var holdToStop: String { t("กดค้างเพื่อหยุด", "Press and hold to stop") }
    var holdToStopHint: String { t("กดค้างที่ใดก็ได้เพื่อหยุด", "Press and hold anywhere to stop") }
    func stoppedAfter(_ time: String) -> String { t("หยุดแล้ว · \(time)", "Stopped · \(time)") }
    var tapToRetry: String { t("แตะเพื่อลองใหม่", "Tap to try again") }
    var hintIdleHold: String { t("หันโทรศัพท์หรือไมค์ไปทางผู้พูด · กดค้างเพื่อหยุด", "Point the phone or mic at the speaker · press and hold to stop") }
    var screenOnAfter: String { t("เปิดหน้าจอค้างไว้หลังหยุด", "Keep screen on after stopping") }
    var screenOnAfterDesc: String {
        t("ระหว่างฟังหน้าจอจะเปิดตลอด หลังหยุดจะเปิดค้างไว้ตามเวลานี้เพื่อให้อ่านคำบรรยายได้ แล้วจึงดับตามปกติ",
          "The screen stays on while listening, then for this long after captions stop so you can still read them, then sleeps as usual")
    }
    var rotationLock: String { t("ล็อกการหมุนหน้าจอ", "Lock screen rotation") }
    var spaceAfter: String { t("เว้นวรรคเมื่อเงียบ", "Add a space after silence") }
    var spaceAfterDesc: String { t("เงียบครบเวลานี้เว้น 1 วรรค เงียบนานเป็นสองเท่าเว้น 2 วรรค (สูงสุด)", "One space after this long, two (the most) after twice as long") }
    var lineAfter: String { t("ขึ้นบรรทัดใหม่เมื่อเงียบ", "Start a new line after silence") }
    var lineAfterDesc: String { t("เงียบครบเวลานี้ขึ้นบรรทัดใหม่ 1 บรรทัด", "One new line after this long") }
    var fontSmaller: String { t("ลดขนาดตัวอักษร", "Smaller text") }
    var fontLarger: String { t("เพิ่มขนาดตัวอักษร", "Larger text") }
    func historyKept(_ days: Int) -> String { t("เก็บไว้ \(days) วันล่าสุด รายการที่เก่ากว่านั้นจะถูกลบอัตโนมัติ", "Kept for \(days) days. Older transcripts are deleted automatically.") }
    var deleteAll: String { t("ล้างทั้งหมด", "Delete all") }
    func deleteAllConfirm(_ n: Int) -> String { t("ล้างประวัติทั้งหมด \(n) รายการหรือไม่", "Delete all transcripts (\(n))?") }
    var deleteAllWarning: String { t("ลบแล้วกู้คืนไม่ได้", "This can’t be undone") }
    var micCouldNotOpen: String { t("เปิดไมโครโฟนไม่ได้", "The microphone could not be opened") }

    func version(_ v: String) -> String { t("เวอร์ชัน \(v)", "Version \(v)") }
    func released(_ d: String) -> String { t("เผยแพร่เมื่อ \(d)", "Released \(d)") }
    var accelerator: String { t("ใช้ Neural Engine หรือ GPU ถ้ามี (Core ML)", "Use the Neural Engine or GPU if available (Core ML)") }
    var acceleratorDesc: String { t("ใช้ได้กับ OpenThai เท่านั้น แอปจะทดสอบเทียบกับ CPU ก่อน แล้วใช้ Core ML เฉพาะเมื่อเร็วกว่าและได้ผลตรงกัน", "Works with OpenThai only. The app compares it with the CPU first and uses Core ML only if it is faster and gives the same result") }
    var acceleratorNotForModel: String { t("โมเดลที่เลือกอยู่ใช้ Core ML ไม่ได้ จึงใช้ CPU", "The selected model can’t use Core ML, so the CPU is used") }
    var acceleratorUntested: String { t("จะทดสอบเมื่อเริ่มคำบรรยายครั้งถัดไป ครั้งแรกจะโหลดนานขึ้นมาก (อาจถึง 1–2 นาที)", "Will be tested the next time captions start. That first start takes much longer (up to a minute or two)") }
    func acceleratorInUse(_ fast: Int, _ cpu: Int) -> String { t("กำลังใช้ Core ML: \(fast) ms เทียบกับ CPU \(cpu) ms", "Using Core ML: \(fast) ms, against \(cpu) ms on the CPU") }
    func acceleratorSlower(_ fast: Int, _ cpu: Int) -> String { t("ใช้ CPU เพราะเร็วกว่า: Core ML \(fast) ms, CPU \(cpu) ms", "Using the CPU, which is faster: Core ML \(fast) ms, CPU \(cpu) ms") }
    var acceleratorFailed: String { t("ใช้ CPU เพราะ Core ML ของเครื่องนี้ใช้กับโมเดลนี้ไม่ได้", "Using the CPU: Core ML on this device can’t run this model") }
    var groupSpeech: String { t("การรู้จำเสียง", "Speech recognition") }
    var groupStartStop: String { t("การเริ่มและหยุด", "Starting and stopping") }
    var groupText: String { t("ข้อความคำบรรยาย", "Caption text") }
    var groupApp: String { t("หน้าจอและภาษา", "Screen and language") }
    var groupPerformance: String { t("ประสิทธิภาพ", "Performance") }
    var quickStart: String { t("เริ่มจากหน้าจอหลัก หน้าจอล็อก หรือปุ่มลัด", "Start from the Home Screen, Lock Screen or a button") }
    var quickStartDesc: String {
        t("แตะครั้งเดียวเพื่อเปิดแอปและเริ่มคำบรรยาย:\n• วิดเจ็ต: แตะค้างที่หน้าจอหลักหรือหน้าจอล็อก › แก้ไข › เพิ่มวิดเจ็ต › คำบรรยายสด\n• ศูนย์ควบคุม: ปัดลงจากมุมขวาบน › + › เพิ่มตัวควบคุม › คำบรรยายสด (iOS 18 ขึ้นไป ใส่ไว้บนหน้าจอล็อกได้ด้วย)\n• ปุ่มแอ็คชั่นหรือ Siri: ตั้งค่า › ปุ่มแอ็คชั่น › คำสั่งลัด › เริ่มคำบรรยายสด หรือพูดว่า “เริ่มคำบรรยายสด”",
          "One tap opens the app and starts captions:\n• Widget: touch and hold the Home Screen or Lock Screen › Edit › Add Widget › Live Captions\n• Control Center: swipe down from the top right › + › Add a Control › Live Captions (iOS 18 and later, also on the Lock Screen)\n• Action button or Siri: Settings › Action Button › Shortcut › Start live captions, or say “Start live captions”")
    }

    static let th = Strings(thai: true)
    static let en = Strings(thai: false)
}
