package vn.edu.parking.dao;

/** Chuẩn hóa cả dữ liệu cũ khi so sánh biển số trên H2 và SQL Server. */
final class PlateSql {
    private PlateSql() { }

    // column chỉ là tên cột cố định trong DAO, không nhận đầu vào của người dùng.
    static String key(String column) {
        return "REPLACE(REPLACE(REPLACE(UPPER(" + column + "), ' ', ''), '-', ''), '.', '')";
    }
}
