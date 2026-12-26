import SwiftUI

extension Color {
    init(hex: UInt32) {
        self.init(red: Double((hex >> 16) & 0xFF) / 255, green: Double((hex >> 8) & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
    }
}

struct CaptionColors {
    let background: Color
    let text: Color
    let partial: Color
    let accent: Color
    let surface: Color
}

func captionColors(_ t: CaptionTheme) -> CaptionColors {
    switch t {
    case .dark: return CaptionColors(background: .black, text: .white, partial: Color(hex: 0x9A9A9A), accent: Color(hex: 0x64B5F6), surface: Color(hex: 0x121212))
    case .highContrast: return CaptionColors(background: .black, text: Color(hex: 0xFFEB3B), partial: Color(hex: 0xB0A060), accent: Color(hex: 0x00E5FF), surface: Color(hex: 0x121212))
    case .light: return CaptionColors(background: .white, text: .black, partial: Color(hex: 0x757575), accent: Color(hex: 0x1565C0), surface: Color(hex: 0xF2F2F2))
    }
}

// Status bar colours, chosen for at least 4.5:1 contrast with their text.
enum Bar {
    static let idle = Color(hex: 0x263238)
    static let listening = Color(hex: 0x1B5E20)
    static let loading = Color(hex: 0xFFB300)
    static let error = Color(hex: 0xC62828)
    static let amber = Color(hex: 0xFFC107)
}
