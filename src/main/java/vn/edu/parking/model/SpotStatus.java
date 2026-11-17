package vn.edu.parking.model;

/**
 * Trạng thái của một vị trí đỗ xe.
 */
public enum SpotStatus {
    AVAILABLE("Còn trống"),
    OCCUPIED("Đang sử dụng"),
    RESERVED("Đặt trước"),
    MAINTENANCE("Bảo trì");

    private final String label;

    SpotStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    public static SpotStatus fromCode(String code) {
        if (code != null) {
            for (SpotStatus s : values()) {
                if (s.name().equalsIgnoreCase(code.trim()) || s.label.equalsIgnoreCase(code.trim())) {
                    return s;
                }
            }
        }
        return AVAILABLE;
    }

    @Override
    public String toString() {
        return label;
    }
}
