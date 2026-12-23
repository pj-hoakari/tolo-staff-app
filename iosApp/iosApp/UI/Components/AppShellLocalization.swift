import Foundation

enum AppShellLocalization {
    static func unreadBadge(count: Int) -> String {
        String(format: String(localized: "app_shell_unread_badge_format"), Int64(count))
    }

    static func unreadCount(count: Int) -> String {
        String(format: String(localized: "app_shell_unread_count_format"), Int64(count))
    }

    static func guestAnnouncementLength(count: Int, max: Int) -> String {
        String(format: String(localized: "app_shell_guest_announcement_length_format"), Int64(count), Int64(max))
    }

    static func targetAuthor(target: String, author: String) -> String {
        String(format: String(localized: "app_shell_target_author_format"), target, author)
    }

    static func staffLabel(name: String) -> String {
        String(format: String(localized: "app_shell_staff_accessibility_format"), name)
    }

    static func staffLabel(name: String, role: String) -> String {
        String(format: String(localized: "app_shell_staff_role_accessibility_format"), name, role)
    }
}
