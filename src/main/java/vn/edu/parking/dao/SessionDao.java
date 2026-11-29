package vn.edu.parking.dao;

import vn.edu.parking.config.ConnectionFactory;
import vn.edu.parking.model.DashboardStats;
import vn.edu.parking.model.ParkingSession;
import vn.edu.parking.model.SpotStatus;
import vn.edu.parking.model.VehicleType;
import vn.edu.parking.util.FormatUtil;

import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Truy xuất dữ liệu lượt gửi xe, lịch sử và số liệu thống kê tổng quan.
 */
public class SessionDao {
    private final ConnectionFactory factory;

    public SessionDao(ConnectionFactory factory) {
        this.factory = factory;
    }

    public boolean hasActiveSessionForPlateForUpdate(Connection c, String plate) throws SQLException {
        String sql = factory.isSqlServer()
                ? "SELECT id FROM sessions WITH (UPDLOCK, HOLDLOCK) WHERE " + PlateSql.key("plate") + " = ? AND status = 'PARKED'"
                : "SELECT id FROM sessions WHERE " + PlateSql.key("plate") + " = ? AND status = 'PARKED' FOR UPDATE";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, FormatUtil.plateKey(plate));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public long insertSession(Connection c, ParkingSession session) throws SQLException {
        String sql = """
                INSERT INTO sessions(ticket_code, plate, type, spot_id, checkin, fee, status, is_monthly_pass, payment_method, operator_in, note)
                VALUES(?, ?, ?, ?, ?, 0, 'PARKED', ?, ?, ?, ?)
                """;
        try (PreparedStatement ps = c.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, session.getTicketCode());
            ps.setString(2, session.getPlate());
            ps.setString(3, session.getVehicleType().getLabel());
            ps.setInt(4, session.getSpotId());
            ps.setTimestamp(5, Timestamp.valueOf(session.getCheckin()));
            ps.setBoolean(6, session.isMonthlyPass());
            ps.setString(7, session.getPaymentMethod() != null ? session.getPaymentMethod() : "Tiền mặt");
            ps.setString(8, session.getOperatorIn());
            ps.setString(9, session.getNote());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
            }
        }
        throw new SQLException("Không lấy được ID lượt gửi vừa tạo.");
    }

    public boolean ticketExists(Connection c, String ticket) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM sessions WHERE ticket_code = ?")) {
            ps.setString(1, ticket);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() && rs.getInt(1) > 0; }
        }
    }

    public boolean hasActiveSessionAtSpotForPlate(Connection c, int spotId, String plate) throws SQLException {
        String sql = "SELECT COUNT(*) FROM sessions WHERE spot_id = ? AND status = 'PARKED' AND "
                + PlateSql.key("plate") + " = ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, spotId);
            ps.setString(2, FormatUtil.plateKey(plate));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    public ParkingSession findActiveByIdForUpdate(Connection c, long sessionId) throws SQLException {
        String lockSql = factory.isSqlServer()
                ? """
                  SELECT x.id, x.ticket_code, x.plate, x.type, x.spot_id, p.code AS spot_code, p.zone,
                         x.checkin, x.checkout, x.fee, x.status, x.is_monthly_pass, x.payment_method,
                         x.operator_in, x.operator_out, x.note
                  FROM sessions x WITH (UPDLOCK, ROWLOCK)
                  JOIN spots p ON p.id = x.spot_id
                  WHERE x.id = ? AND x.status = 'PARKED'
                  """
                : """
                  SELECT x.id, x.ticket_code, x.plate, x.type, x.spot_id, p.code AS spot_code, p.zone,
                         x.checkin, x.checkout, x.fee, x.status, x.is_monthly_pass, x.payment_method,
                         x.operator_in, x.operator_out, x.note
                  FROM sessions x
                  JOIN spots p ON p.id = x.spot_id
                  WHERE x.id = ? AND x.status = 'PARKED'
                  FOR UPDATE
                  """;
        try (PreparedStatement ps = c.prepareStatement(lockSql)) {
            ps.setLong(1, sessionId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapSession(rs) : null;
            }
        }
    }

    public ParkingSession findActiveByPlateOrTicket(String keyword) throws SQLException {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        String k = FormatUtil.extractLookupKey(keyword);
        String sql = """
                SELECT x.id, x.ticket_code, x.plate, x.type, x.spot_id, p.code AS spot_code, p.zone,
                       x.checkin, x.checkout, x.fee, x.status, x.is_monthly_pass, x.payment_method,
                       x.operator_in, x.operator_out, x.note
                FROM sessions x
                JOIN spots p ON p.id = x.spot_id
                WHERE x.status = 'PARKED' AND (%s = ? OR UPPER(COALESCE(x.ticket_code, '')) = ? OR UPPER(p.code) = ?)
                """.formatted(PlateSql.key("x.plate"));
        try (Connection c = factory.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, FormatUtil.plateKey(k));
            ps.setString(2, k);
            ps.setString(3, k);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? mapSession(rs) : null;
            }
        }
    }

    public boolean completeSession(Connection c, long sessionId, LocalDateTime checkout, long fee,
                                   boolean monthlyPass, String paymentMethod, String operatorOut) throws SQLException {
        String sql = """
                UPDATE sessions
                SET checkout = ?, fee = ?, status = 'COMPLETED', is_monthly_pass = ?, payment_method = ?, operator_out = ?
                WHERE id = ? AND status = 'PARKED'
                """;
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(checkout));
            ps.setLong(2, fee);
            ps.setBoolean(3, monthlyPass);
            ps.setString(4, paymentMethod);
            ps.setString(5, operatorOut);
            ps.setLong(6, sessionId);
            return ps.executeUpdate() == 1;
        }
    }

    public List<ParkingSession> findActiveSessions(String keyword, VehicleType typeFilter) throws SQLException {
        StringBuilder sql = new StringBuilder("""
                SELECT x.id, x.ticket_code, x.plate, x.type, x.spot_id, p.code AS spot_code, p.zone,
                       x.checkin, x.checkout, x.fee, x.status, x.is_monthly_pass, x.payment_method,
                       x.operator_in, x.operator_out, x.note
                FROM sessions x
                JOIN spots p ON p.id = x.spot_id
                WHERE x.status = 'PARKED'
                """);
        List<Object> params = new ArrayList<>();
        if (typeFilter != null) {
            sql.append(" AND x.type = ?");
            params.add(typeFilter.getLabel());
        }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (" + PlateSql.key("x.plate") + " LIKE ? OR UPPER(COALESCE(x.ticket_code, '')) LIKE ? OR UPPER(p.code) LIKE ?)");
            String like = "%" + keyword.trim().toUpperCase() + "%";
            params.add("%" + FormatUtil.plateKey(keyword) + "%");
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY x.checkin ASC");
        return queryList(sql.toString(), params);
    }

    public List<ParkingSession> searchHistory(LocalDate fromDate, LocalDate toDate,
                                              VehicleType typeFilter, String statusFilter, String keyword) throws SQLException {
        StringBuilder sql = new StringBuilder("""
                SELECT x.id, x.ticket_code, x.plate, x.type, x.spot_id, p.code AS spot_code, p.zone,
                       x.checkin, x.checkout, x.fee, x.status, x.is_monthly_pass, x.payment_method,
                       x.operator_in, x.operator_out, x.note
                FROM sessions x
                JOIN spots p ON p.id = x.spot_id
                WHERE 1=1
                """);
        List<Object> params = new ArrayList<>();
        if (fromDate != null) {
            sql.append(" AND COALESCE(x.checkout, x.checkin) >= ?");
            params.add(Timestamp.valueOf(fromDate.atStartOfDay()));
        }
        if (toDate != null) {
            sql.append(" AND COALESCE(x.checkout, x.checkin) < ?");
            params.add(Timestamp.valueOf(toDate.plusDays(1).atStartOfDay()));
        }
        if (typeFilter != null) {
            sql.append(" AND x.type = ?");
            params.add(typeFilter.getLabel());
        }
        if (statusFilter != null && !statusFilter.isBlank() && !"ALL".equalsIgnoreCase(statusFilter)) {
            sql.append(" AND x.status = ?");
            params.add(statusFilter);
        }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (" + PlateSql.key("x.plate") + " LIKE ? OR UPPER(COALESCE(x.ticket_code, '')) LIKE ? OR UPPER(p.code) LIKE ?)");
            String like = "%" + keyword.trim().toUpperCase() + "%";
            params.add("%" + FormatUtil.plateKey(keyword) + "%");
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY x.id DESC");
        return queryList(sql.toString(), params);
    }

    public DashboardStats loadDashboardStats() throws SQLException {
        DashboardStats stats = new DashboardStats();
        try (Connection c = factory.getConnection()) {
            loadSpotAndTypeStats(c, stats);
            loadRevenueAndPassStats(c, stats);
            loadSevenDayRevenue(c, stats);
        }
        return stats;
    }

    private void loadSpotAndTypeStats(Connection c, DashboardStats stats) throws SQLException {
        String sql = "SELECT zone, type, status, occupied FROM spots";
        int total = 0, avail = 0, occ = 0, res = 0, maint = 0;
        Map<VehicleType, int[]> byType = stats.getOccupancyByType();
        for (VehicleType vt : VehicleType.values()) {
            byType.put(vt, new int[]{0, 0});
        }
        Map<String, int[]> byZone = stats.getZoneStats();

        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                total++;
                String zone = rs.getString("zone");
                VehicleType vt = VehicleType.fromLabel(rs.getString("type"));
                boolean isOcc = rs.getBoolean("occupied");
                SpotStatus st = isOcc ? SpotStatus.OCCUPIED : SpotStatus.fromCode(rs.getString("status"));
                switch (st) {
                    case OCCUPIED -> occ++;
                    case RESERVED -> res++;
                    case MAINTENANCE -> maint++;
                    default -> avail++;
                }
                int[] typeCounts = byType.get(vt);
                typeCounts[1]++;
                if (st == SpotStatus.OCCUPIED) {
                    typeCounts[0]++;
                }
                int[] zc = byZone.computeIfAbsent(zone, k -> new int[]{0, 0});
                zc[1]++;
                if (st == SpotStatus.OCCUPIED) {
                    zc[0]++;
                }
            }
        }
        stats.setTotalSpots(total);
        stats.setAvailableSpots(avail);
        stats.setOccupiedSpots(occ);
        stats.setReservedSpots(res);
        stats.setMaintenanceSpots(maint);
    }

    private void loadRevenueAndPassStats(Connection c, DashboardStats stats) throws SQLException {
        LocalDate today = LocalDate.now();
        Timestamp startToday = Timestamp.valueOf(today.atStartOfDay());
        Timestamp startTomorrow = Timestamp.valueOf(today.plusDays(1).atStartOfDay());
        Timestamp startMonth = Timestamp.valueOf(today.withDayOfMonth(1).atStartOfDay());

        try (Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM sessions WHERE status = 'PARKED'")) {
            if (rs.next()) {
                stats.setParkedCount(rs.getInt(1));
            }
        }

        String revSql = """
                SELECT COALESCE(SUM(CASE WHEN checkout >= ? AND checkout < ? THEN fee ELSE 0 END), 0),
                       COALESCE(SUM(CASE WHEN checkout >= ? AND checkout < ? THEN fee ELSE 0 END), 0)
                FROM sessions
                WHERE status = 'COMPLETED'
                """;
        try (PreparedStatement ps = c.prepareStatement(revSql)) {
            ps.setTimestamp(1, startToday);
            ps.setTimestamp(2, startTomorrow);
            ps.setTimestamp(3, startMonth);
            ps.setTimestamp(4, startTomorrow);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    stats.setTodayRevenue(rs.getLong(1) + sumPassPayments(c, startToday, startTomorrow, null, null));
                    stats.setMonthRevenue(rs.getLong(2) + sumPassPayments(c, startMonth, startTomorrow, null, null));
                }
            }
        }

        String passSql = "SELECT COUNT(*) FROM monthly_passes WHERE active = ? AND start_date <= ? AND end_date >= ?";
        try (PreparedStatement ps = c.prepareStatement(passSql)) {
            ps.setBoolean(1, true);
            ps.setDate(2, Date.valueOf(today));
            ps.setDate(3, Date.valueOf(today));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    stats.setActiveMonthlyPasses(rs.getInt(1));
                }
            }
        }
    }

    private void loadSevenDayRevenue(Connection c, DashboardStats stats) throws SQLException {
        LocalDate today = LocalDate.now();
        LocalDate start = today.minusDays(6);
        Map<LocalDate, Long> daily = new LinkedHashMap<>();
        for (int i = 0; i < 7; i++) {
            daily.put(start.plusDays(i), 0L);
        }

        String sql = "SELECT checkout, fee FROM sessions WHERE status = 'COMPLETED' AND checkout >= ? AND checkout < ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(start.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(today.plusDays(1).atStartOfDay()));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Timestamp ts = rs.getTimestamp(1);
                    if (ts != null) {
                        LocalDate d = ts.toLocalDateTime().toLocalDate();
                        long fee = rs.getLong(2);
                        daily.computeIfPresent(d, (k, v) -> v + fee);
                    }
                }
            }
        }
        addPassPaymentRevenue(c, Timestamp.valueOf(start.atStartOfDay()),
                Timestamp.valueOf(today.plusDays(1).atStartOfDay()), daily);
        stats.setDailyRevenues(daily);
    }

    public long sumMonthlyPassPaymentRevenue(LocalDate from, LocalDate to, VehicleType type, String keyword) throws SQLException {
        try (Connection c = factory.getConnection()) {
            Timestamp start = from == null ? null : Timestamp.valueOf(from.atStartOfDay());
            Timestamp end = to == null ? null : Timestamp.valueOf(to.plusDays(1).atStartOfDay());
            return sumPassPayments(c, start, end, type, keyword);
        }
    }

    private long sumPassPayments(Connection c, Timestamp from, Timestamp to, VehicleType type, String keyword) throws SQLException {
        StringBuilder sql = new StringBuilder("SELECT COALESCE(SUM(pp.amount), 0) FROM monthly_pass_payments pp JOIN monthly_passes m ON m.id = pp.pass_id WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (from != null) { sql.append(" AND pp.paid_at >= ?"); params.add(from); }
        if (to != null) { sql.append(" AND pp.paid_at < ?"); params.add(to); }
        if (type != null) { sql.append(" AND m.vehicle_type = ?"); params.add(type.getLabel()); }
        if (keyword != null && !keyword.isBlank()) {
            sql.append(" AND (" + PlateSql.key("m.plate") + " LIKE ? OR UPPER(m.owner_name) LIKE ? OR COALESCE(m.phone, '') LIKE ?)");
            String kw = keyword.trim();
            params.add("%" + FormatUtil.plateKey(kw) + "%");
            params.add("%" + kw.toUpperCase() + "%");
            params.add("%" + kw + "%");
        }
        try (PreparedStatement ps = c.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                Object value = params.get(i);
                if (value instanceof Timestamp ts) ps.setTimestamp(i + 1, ts);
                else ps.setObject(i + 1, value);
            }
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getLong(1) : 0L; }
        }
    }

    private void addPassPaymentRevenue(Connection c, Timestamp from, Timestamp to, Map<LocalDate, Long> daily) throws SQLException {
        String sql = "SELECT paid_at, amount FROM monthly_pass_payments WHERE paid_at >= ? AND paid_at < ?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setTimestamp(1, from);
            ps.setTimestamp(2, to);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Timestamp ts = rs.getTimestamp(1);
                    if (ts != null) {
                        LocalDate day = ts.toLocalDateTime().toLocalDate();
                        long amount = rs.getLong(2);
                        daily.computeIfPresent(day, (k, v) -> v + amount);
                    }
                }
            }
        }
    }

    private List<ParkingSession> queryList(String sql, List<Object> params) throws SQLException {
        List<ParkingSession> list = new ArrayList<>();
        try (Connection c = factory.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.size(); i++) {
                Object val = params.get(i);
                if (val instanceof Timestamp ts) {
                    ps.setTimestamp(i + 1, ts);
                } else {
                    ps.setObject(i + 1, val);
                }
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapSession(rs));
                }
            }
        }
        return list;
    }

    private ParkingSession mapSession(ResultSet rs) throws SQLException {
        ParkingSession s = new ParkingSession();
        s.setId(rs.getLong("id"));
        s.setTicketCode(rs.getString("ticket_code"));
        s.setPlate(rs.getString("plate"));
        s.setVehicleType(VehicleType.fromLabel(rs.getString("type")));
        s.setSpotId(rs.getInt("spot_id"));
        s.setSpotCode(rs.getString("spot_code"));
        s.setZone(rs.getString("zone"));
        Timestamp in = rs.getTimestamp("checkin");
        if (in != null) {
            s.setCheckin(in.toLocalDateTime());
        }
        Timestamp out = rs.getTimestamp("checkout");
        if (out != null) {
            s.setCheckout(out.toLocalDateTime());
        }
        s.setFee(rs.getLong("fee"));
        s.setStatus(rs.getString("status"));
        s.setMonthlyPass(rs.getBoolean("is_monthly_pass"));
        s.setPaymentMethod(rs.getString("payment_method"));
        s.setOperatorIn(rs.getString("operator_in"));
        s.setOperatorOut(rs.getString("operator_out"));
        s.setNote(rs.getString("note"));
        return s;
    }
}
