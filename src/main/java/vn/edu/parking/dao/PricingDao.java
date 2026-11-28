package vn.edu.parking.dao;

import vn.edu.parking.config.ConnectionFactory;
import vn.edu.parking.model.PricingRule;
import vn.edu.parking.model.VehicleType;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.EnumMap;
import java.util.Map;

/**
 * Truy xuất và cập nhật cấu hình bảng giá gửi xe.
 */
public class PricingDao {
    private final ConnectionFactory factory;

    public PricingDao(ConnectionFactory factory) {
        this.factory = factory;
    }

    public Map<VehicleType, PricingRule> findAllMap() throws SQLException {
        Map<VehicleType, PricingRule> map = new EnumMap<>(VehicleType.class);
        String sql = "SELECT vehicle_type, hourly_rate, free_minutes, overnight_surcharge, daily_cap, monthly_price FROM pricing_rules";
        try (Connection c = factory.getConnection();
             Statement s = c.createStatement();
             ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                PricingRule rule = mapRule(rs);
                map.put(rule.getVehicleType(), rule);
            }
        }
        return map;
    }

    public PricingRule findByType(Connection c, VehicleType type) throws SQLException {
        String sql = "SELECT vehicle_type, hourly_rate, free_minutes, overnight_surcharge, daily_cap, monthly_price FROM pricing_rules WHERE vehicle_type = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, type.getLabel());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRule(rs);
                }
            }
        }
        return defaultRuleFor(type);
    }

    public void saveRule(PricingRule rule) throws SQLException {
        factory.inWriteTransaction(c -> { saveRule(c, rule); return null; });
    }

    public void saveRule(Connection c, PricingRule rule) throws SQLException {
        String updateSql = "UPDATE pricing_rules SET hourly_rate = ?, free_minutes = ?, overnight_surcharge = ?, daily_cap = ?, monthly_price = ? WHERE vehicle_type = ?";
        try (PreparedStatement ps = c.prepareStatement(updateSql)) {
            ps.setLong(1, rule.getHourlyRate());
            ps.setInt(2, rule.getFreeMinutes());
            ps.setLong(3, rule.getOvernightSurcharge());
            ps.setLong(4, rule.getDailyCap());
            ps.setLong(5, rule.getMonthlyPrice());
            ps.setString(6, rule.getVehicleType().getLabel());
            if (ps.executeUpdate() == 0) {
                try (PreparedStatement ins = c.prepareStatement(
                        "INSERT INTO pricing_rules(vehicle_type, hourly_rate, free_minutes, overnight_surcharge, daily_cap, monthly_price) VALUES(?,?,?,?,?,?)")) {
                    ins.setString(1, rule.getVehicleType().getLabel());
                    ins.setLong(2, rule.getHourlyRate());
                    ins.setInt(3, rule.getFreeMinutes());
                    ins.setLong(4, rule.getOvernightSurcharge());
                    ins.setLong(5, rule.getDailyCap());
                    ins.setLong(6, rule.getMonthlyPrice());
                    ins.executeUpdate();
                }
            }
        }
    }

    public static PricingRule defaultRuleFor(VehicleType type) {
        return switch (type) {
            case CAR -> new PricingRule(VehicleType.CAR, 20_000, 0, 50_000, 200_000, 1_200_000);
            case ELECTRIC -> new PricingRule(VehicleType.ELECTRIC, 3_000, 15, 5_000, 35_000, 80_000);
            case MOTORBIKE -> new PricingRule(VehicleType.MOTORBIKE, 5_000, 0, 10_000, 50_000, 120_000);
        };
    }

    private PricingRule mapRule(ResultSet rs) throws SQLException {
        return new PricingRule(
                VehicleType.fromLabel(rs.getString("vehicle_type")),
                rs.getLong("hourly_rate"),
                rs.getInt("free_minutes"),
                rs.getLong("overnight_surcharge"),
                rs.getLong("daily_cap"),
                rs.getLong("monthly_price")
        );
    }
}
