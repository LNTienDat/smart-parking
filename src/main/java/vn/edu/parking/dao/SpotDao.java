package vn.edu.parking.dao;

import vn.edu.parking.config.ConnectionFactory;
import vn.edu.parking.model.ParkingSpot;
import vn.edu.parking.model.SpotStatus;
import vn.edu.parking.model.VehicleType;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Truy xuất dữ liệu vị trí đỗ xe và trạng thái sử dụng thực tế.
 */
public class SpotDao {
    private final ConnectionFactory factory;

    public SpotDao(ConnectionFactory factory) {
        this.factory = factory;
    }

    public List<ParkingSpot> findAllWithOccupancy() throws SQLException {
        String sql = """
                SELECT p.id, p.code, p.zone, p.type, p.status, p.occupied,
                       s.id AS session_id, s.plate, s.ticket_code, s.checkin
                FROM spots p
                LEFT JOIN sessions s ON s.spot_id = p.id AND s.status = 'PARKED'
                ORDER BY p.zone, p.code
                """;
        List<ParkingSpot> list = new ArrayList<>();
        try (Connection c = factory.getConnection();
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                ParkingSpot spot = mapSpot(rs);
                long sid = rs.getLong("session_id");
                if (!rs.wasNull()) {
                    spot.setCurrentSessionId(sid);
                    spot.setCurrentPlate(rs.getString("plate"));
                    spot.setCurrentTicketCode(rs.getString("ticket_code"));
                    Timestamp ts = rs.getTimestamp("checkin");
                    if (ts != null) {
                        spot.setCurrentCheckin(ts.toLocalDateTime());
                    }
                }
                list.add(spot);
            }
        }
        return list;
    }

    public ParkingSpot findById(int id) throws SQLException {
        String sql = "SELECT id, code, zone, type, status, occupied FROM spots WHERE id = ?";
        try (Connection c = factory.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapSpot(rs) : null;
            }
        }
    }

    public ParkingSpot findAvailableSpotForUpdate(Connection c, VehicleType type, Integer preferredSpotId)
            throws SQLException {
        boolean sqlServer = factory.isSqlServer();
        if (preferredSpotId != null) {
            String lockHint = sqlServer ? " WITH (UPDLOCK, ROWLOCK)" : " FOR UPDATE";
            String sql = sqlServer
                    ? "SELECT id, code, zone, type, status, occupied FROM spots" + lockHint + " WHERE id = ?"
                    : "SELECT id, code, zone, type, status, occupied FROM spots WHERE id = ?" + lockHint;
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setInt(1, preferredSpotId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return null;
                    }
                    ParkingSpot spot = mapSpot(rs);
                    if (spot.getVehicleType() != type) {
                        throw new IllegalArgumentException("Vị trí " + spot.getCode() + " chỉ dành cho " + spot.getVehicleType().getLabel() + ".");
                    }
                    if (spot.isOccupied() || spot.getStatus() == SpotStatus.MAINTENANCE) {
                        return null;
                    }
                    return spot;
                }
            }
        }

        String sql = sqlServer
                ? "SELECT TOP (1) id, code, zone, type, status, occupied FROM spots WITH (UPDLOCK, ROWLOCK) WHERE type = ? AND occupied = 0 AND status = 'AVAILABLE' ORDER BY code"
                : "SELECT id, code, zone, type, status, occupied FROM spots WHERE type = ? AND occupied = FALSE AND status = 'AVAILABLE' ORDER BY code LIMIT 1 FOR UPDATE";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, type.getLabel());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapSpot(rs) : null;
            }
        }
    }

    public boolean markOccupied(Connection c, int spotId) throws SQLException {
        String sql = "UPDATE spots SET occupied = ?, status = 'OCCUPIED' WHERE id = ? AND occupied = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setBoolean(1, true);
            ps.setInt(2, spotId);
            ps.setBoolean(3, false);
            return ps.executeUpdate() == 1;
        }
    }

    public void releaseSpot(Connection c, int spotId, SpotStatus targetStatus) throws SQLException {
        String sql = "UPDATE spots SET occupied = ?, status = ? WHERE id = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setBoolean(1, false);
            ps.setString(2, targetStatus.name());
            ps.setInt(3, spotId);
            ps.executeUpdate();
        }
    }

    public void releaseExpiredReservedSpots(LocalDate onDate) throws SQLException {
        String sql = """
                UPDATE spots SET status = 'AVAILABLE'
                WHERE status = 'RESERVED' AND occupied = ?
                  AND id NOT IN (
                      SELECT assigned_spot_id FROM monthly_passes
                      WHERE assigned_spot_id IS NOT NULL AND active = ? AND start_date <= ? AND end_date >= ?
                  )
                """;
        try (Connection c = factory.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setBoolean(1, false);
            ps.setBoolean(2, true);
            ps.setDate(3, Date.valueOf(onDate));
            ps.setDate(4, Date.valueOf(onDate));
            ps.executeUpdate();
        }
    }

    public void createSpot(String code, String zone, VehicleType type) throws SQLException {
        String normalized = code.trim().toUpperCase();
        try (Connection c = factory.getConnection()) {
            try (PreparedStatement chk = c.prepareStatement("SELECT COUNT(*) FROM spots WHERE UPPER(code) = ?")) {
                chk.setString(1, normalized);
                try (ResultSet rs = chk.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) {
                        throw new IllegalArgumentException("Mã vị trí " + normalized + " đã tồn tại.");
                    }
                }
            }
            String sql = "INSERT INTO spots(code, zone, type, status, occupied) VALUES(?, ?, ?, 'AVAILABLE', ?)";
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, normalized);
                ps.setString(2, zone.trim());
                ps.setString(3, type.getLabel());
                ps.setBoolean(4, false);
                ps.executeUpdate();
            }
        }
    }

    public void updateSpotStatus(int spotId, SpotStatus status) throws SQLException {
        if (status == SpotStatus.OCCUPIED) {
            throw new IllegalArgumentException("Không thể đặt trạng thái Đang sử dụng thủ công.");
        }
        String sql = "UPDATE spots SET status = ? WHERE id = ? AND occupied = ?";
        try (Connection c = factory.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, status.name());
            ps.setInt(2, spotId);
            ps.setBoolean(3, false);
            if (ps.executeUpdate() == 0) {
                throw new IllegalStateException("Vị trí đang có xe đỗ, không thể đổi trạng thái.");
            }
        }
    }

    public void updateSpotDetails(int spotId, String zone, VehicleType type) throws SQLException {
        String sql = "UPDATE spots SET zone = ?, type = ? WHERE id = ? AND occupied = ?";
        try (Connection c = factory.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, zone.trim());
            ps.setString(2, type.getLabel());
            ps.setInt(3, spotId);
            ps.setBoolean(4, false);
            if (ps.executeUpdate() == 0) {
                throw new IllegalStateException("Vị trí đang có xe đỗ, không thể chỉnh sửa khu vực hoặc loại xe.");
            }
        }
    }

    public void deleteSpot(int spotId) throws SQLException {
        try (Connection c = factory.getConnection()) {
            try (PreparedStatement chk = c.prepareStatement("SELECT COUNT(*) FROM sessions WHERE spot_id = ?")) {
                chk.setInt(1, spotId);
                try (ResultSet rs = chk.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) {
                        throw new IllegalStateException("Vị trí này đã có lịch sử gửi xe nên không thể xóa. Hãy chuyển sang trạng thái Bảo trì.");
                    }
                }
            }
            try (PreparedStatement chkPass = c.prepareStatement("SELECT COUNT(*) FROM monthly_passes WHERE assigned_spot_id = ? AND active = ?")) {
                chkPass.setInt(1, spotId);
                chkPass.setBoolean(2, true);
                try (ResultSet rs = chkPass.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) {
                        throw new IllegalStateException("Vị trí đang được gán cố định cho một vé tháng còn hoạt động.");
                    }
                }
            }
            try (PreparedStatement clearPass = c.prepareStatement("UPDATE monthly_passes SET assigned_spot_id = NULL WHERE assigned_spot_id = ?")) {
                clearPass.setInt(1, spotId);
                clearPass.executeUpdate();
            }
            try (PreparedStatement del = c.prepareStatement("DELETE FROM spots WHERE id = ? AND occupied = ?")) {
                del.setInt(1, spotId);
                del.setBoolean(2, false);
                if (del.executeUpdate() == 0) {
                    throw new IllegalStateException("Không thể xóa vị trí đang có xe đỗ.");
                }
            }
        }
    }

    private ParkingSpot mapSpot(ResultSet rs) throws SQLException {
        ParkingSpot spot = new ParkingSpot();
        spot.setId(rs.getInt("id"));
        spot.setCode(rs.getString("code"));
        spot.setZone(rs.getString("zone"));
        spot.setVehicleType(VehicleType.fromLabel(rs.getString("type")));
        spot.setOccupied(rs.getBoolean("occupied"));
        SpotStatus st = SpotStatus.fromCode(rs.getString("status"));
        if (spot.isOccupied()) {
            st = SpotStatus.OCCUPIED;
        }
        spot.setStatus(st);
        return spot;
    }
}
