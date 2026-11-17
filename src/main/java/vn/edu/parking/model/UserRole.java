package vn.edu.parking.model;

/**
 * Vai trò người dùng trong hệ thống quản lý bãi xe.
 */
public enum UserRole {
    ADMIN("Quản trị viên"),
    STAFF("Nhân viên trực bãi");

    private final String label;

    UserRole(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public static UserRole fromCode(String code) {
        if (code != null) {
            for (UserRole role : values()) {
                if (role.name().equalsIgnoreCase(code.trim())) {
                    return role;
                }
            }
        }
        return STAFF;
    }

    @Override
    public String toString() {
        return label;
    }
}
