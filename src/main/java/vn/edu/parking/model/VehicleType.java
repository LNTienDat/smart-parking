package vn.edu.parking.model;

/**
 * Loại phương tiện được hỗ trợ trong bãi đỗ xe thông minh.
 */
public enum VehicleType {
    MOTORBIKE("Xe máy", "M", "Khu A - Xe máy"),
    CAR("Ô tô", "O", "Khu B - Ô tô"),
    ELECTRIC("Xe điện", "E", "Khu E - Xe điện");

    private final String label;
    private final String prefix;
    private final String defaultZone;

    VehicleType(String label, String prefix, String defaultZone) {
        this.label = label;
        this.prefix = prefix;
        this.defaultZone = defaultZone;
    }

    public String getLabel() {
        return label;
    }

    public String getPrefix() {
        return prefix;
    }

    public String getDefaultZone() {
        return defaultZone;
    }

    public static VehicleType fromLabel(String label) {
        if (label != null) {
            String normalized = label.trim();
            for (VehicleType type : values()) {
                if (type.label.equalsIgnoreCase(normalized) || type.name().equalsIgnoreCase(normalized)) {
                    return type;
                }
            }
        }
        return MOTORBIKE;
    }

    @Override
    public String toString() {
        return label;
    }
}
