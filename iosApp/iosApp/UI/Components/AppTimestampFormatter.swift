import Foundation

enum AppTimestampFormatter {
    /// Formats raw ISO-8601 timestamps in the device's local time zone and locale.
    /// Non-timestamp labels (for example preformatted time strings) are returned unchanged.
    static func format(
        _ raw: String,
        timeZone: TimeZone = .current,
        locale: Locale = .current
    ) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty, let date = parse(trimmed) else {
            return raw
        }
        let formatter = DateFormatter()
        formatter.locale = locale
        formatter.timeZone = timeZone
        formatter.dateStyle = .short
        formatter.timeStyle = .short
        return formatter.string(from: date)
    }

    static func formatOptional(
        _ raw: String?,
        timeZone: TimeZone = .current,
        locale: Locale = .current
    ) -> String? {
        guard let raw else { return nil }
        return format(raw, timeZone: timeZone, locale: locale)
    }

    private static func parse(_ value: String) -> Date? {
        let formatter = ISO8601DateFormatter()
        formatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let date = formatter.date(from: value) {
            return date
        }
        formatter.formatOptions = [.withInternetDateTime]
        return formatter.date(from: value)
    }
}
