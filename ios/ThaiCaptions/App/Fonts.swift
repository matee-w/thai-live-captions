import CoreText
import SwiftUI

/// Keeps the one caption font the user imported from a .ttf/.otf file.
final class FontStore {
    private let file: URL
    /// PostScript name of the imported font, once registered.
    private(set) var customName: String?

    init() {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("fonts", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        file = dir.appendingPathComponent("custom.font")
        if FileManager.default.fileExists(atPath: file.path) { customName = register(file) }
    }

    var exists: Bool { customName != nil }

    /// The PostScript name of the first font in the file, or nil if it isn't a usable font.
    private static func fontName(_ url: URL) -> String? {
        guard let descs = CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor], let d = descs.first else { return nil }
        return CTFontDescriptorCopyAttribute(d, kCTFontNameAttribute) as? String
    }

    private func register(_ url: URL) -> String? {
        guard let name = Self.fontName(url) else { return nil }
        // Fails harmlessly when a font of that name is already registered (e.g. a bundled one).
        CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
        return name
    }

    /// Copies the picked file in and checks it can be loaded. Returns its display name, or nil if it isn't a usable font.
    func importFont(from picked: URL) -> String? {
        let scoped = picked.startAccessingSecurityScopedResource()
        defer { if scoped { picked.stopAccessingSecurityScopedResource() } }
        let tmp = file.deletingLastPathComponent().appendingPathComponent("import.tmp")
        let fm = FileManager.default
        try? fm.removeItem(at: tmp)
        guard (try? fm.copyItem(at: picked, to: tmp)) != nil else { return nil }
        guard Self.fontName(tmp) != nil else { try? fm.removeItem(at: tmp); return nil }
        if fm.fileExists(atPath: file.path) { CTFontManagerUnregisterFontsForURL(file as CFURL, .process, nil) }
        try? fm.removeItem(at: file)
        guard (try? fm.moveItem(at: tmp, to: file)) != nil, let name = register(file) else { return nil }
        customName = name
        return picked.deletingPathExtension().lastPathComponent
    }
}

extension CaptionFont {
    /// PostScript names of the bundled fonts (files from the Android app, SIL OFL 1.1).
    var bundledName: String? {
        switch self {
        case .sarabun: return "Sarabun-Regular"
        case .notoLooped: return "NotoSansThaiLooped-Regular"
        case .kanit: return "Kanit-Regular"
        case .prompt: return "Prompt-Regular"
        case .system, .custom: return nil
        }
    }
}

/// The caption typeface chosen in Settings, at a fixed size (captions have their own size setting).
func captionFont(_ f: CaptionFont, size: Double, fonts: FontStore) -> Font {
    let name = f == .custom ? fonts.customName : f.bundledName
    if let name { return .custom(name, fixedSize: size) }
    return .system(size: size)
}
