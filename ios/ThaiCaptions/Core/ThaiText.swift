import Foundation

/// Thai combines vowels and tone marks with the consonant before them into one `Character`, so
/// counting or slicing by `Character` shifts positions as text grows. All positions in the caption
/// logic are counted in Unicode scalars instead (the same as UTF-16 units for Thai), like the
/// Android version.
extension String {
    var scalarCount: Int { unicodeScalars.count }

    func scalarsHavePrefix(_ prefix: String) -> Bool {
        unicodeScalars.starts(with: prefix.unicodeScalars)
    }

    /// Everything after the first `n` scalars.
    func droppingScalars(_ n: Int) -> String {
        String(String.UnicodeScalarView(unicodeScalars.dropFirst(n)))
    }

    /// Trims spaces and new lines at both ends, like Kotlin's `trim()`.
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }

    var trimmedStart: String {
        String(String.UnicodeScalarView(unicodeScalars.drop { $0.properties.isWhitespace }))
    }

    var trimmedEnd: String {
        var s = unicodeScalars[...]
        while let l = s.last, l.properties.isWhitespace { s = s.dropLast() }
        return String(String.UnicodeScalarView(s))
    }

    var endsWithWhitespace: Bool { unicodeScalars.last?.properties.isWhitespace == true }
}

extension Unicode.Scalar {
    var isAsciiLetterOrDigit: Bool {
        value < 128 && (properties.isAlphabetic || ("0"..."9").contains(self))
    }
}
