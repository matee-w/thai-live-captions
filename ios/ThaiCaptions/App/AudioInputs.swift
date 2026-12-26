import AVFoundation

enum InputKind { case builtin, wired, usb, bluetooth }

struct InputDevice: Identifiable, Hashable {
    let uid: String
    let kind: InputKind
    let name: String
    var id: String { uid }
}

enum AudioInputs {
    /// Microphones the app can record from, built-in first. iOS only lists Bluetooth mics while
    /// the audio session allows them, so the session is set up first.
    static func list() -> [InputDevice] {
        let session = AVAudioSession.sharedInstance()
        if session.category != .playAndRecord {
            try? session.setCategory(.playAndRecord, mode: .measurement, options: [.allowBluetoothHFP, .defaultToSpeaker])
        }
        let out: [InputDevice] = (session.availableInputs ?? []).compactMap { p in
            let kind: InputKind
            switch p.portType {
            case .builtInMic: kind = .builtin
            case .headsetMic, .lineIn: kind = .wired
            case .usbAudio: kind = .usb
            case .bluetoothHFP: kind = .bluetooth
            default: return nil
            }
            return InputDevice(uid: p.uid, kind: kind, name: p.portName)
        }
        let builtin = out.first { $0.kind == .builtin }
        return (builtin.map { [$0] } ?? []) + out.filter { $0.kind != .builtin }
    }
}

extension Strings {
    func mic(_ kind: InputKind?) -> String {
        switch kind {
        case .builtin: return micBuiltin
        case .wired: return micWired
        case .usb: return micUsb
        case .bluetooth: return micBluetooth
        case nil: return micDefault
        }
    }
}
