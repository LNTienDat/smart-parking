# Smart Parking — Phần mềm Quản lý Bãi đỗ xe Thông minh

## Bản sửa lỗi 1.0.2 — 28/11/2026

Bản ZIP phát hành gồm mã nguồn và file `target/smart-parking-1.0.2.jar` đã build.
Người nhận chỉ cần giải nén **toàn bộ ZIP**, cài JDK 17 trở lên, rồi nhấp đúp `run-demo.bat`.
Không cần Maven hoặc SQL Server để chạy bản Demo Offline. Tệp chạy ưu tiên `JAVA_HOME`,
sau đó tìm JDK trong các thư mục cài đặt thông dụng và `PATH`; không đổi cấu hình Java của máy.
Nếu không tìm được JDK, đặt `JAVA_HOME` trỏ đến thư mục JDK đã cài.

Các lỗi đã sửa và cách kiểm thử được ghi trong [CHANGELOG.md](CHANGELOG.md).
Kết quả 57 bài kiểm thử và giới hạn kiểm chứng được ghi trong [KIEM-THU-1.0.2.md](KIEM-THU-1.0.2.md).
Toàn bộ mã ứng dụng và mã kiểm thử đều là Java. Các file `.bat` chỉ tìm Java và chạy JAR trên Windows.
Chế độ H2 lưu dữ liệu trong bộ nhớ: dữ liệu demo được tạo lại khi khởi động ứng dụng mới.

Ứng dụng Desktop viết hoàn toàn bằng **Java (Java 17+ / Swing + FlatLaf)** kết nối **Microsoft SQL Server 2022** qua JDBC, giải quyết đầy đủ bài toán vận hành bãi đỗ xe thông minh theo kiến trúc phân lớp (`Model - DAO - Service - UI`).

## Các tính năng nổi bật

1. **Đăng nhập & Phân quyền (RBAC)**
   - Phân chia vai trò `ADMIN` (Quản trị viên) và `STAFF` (Nhân viên trực cổng).
   - Mật khẩu băm an toàn bằng `PBKDF2WithHmacSHA256` kèm salt ngẫu nhiên.
   - Tài khoản khởi tạo mặc định (có thể đổi mật khẩu và tạo thêm trong mục Quản trị):
     - Quản trị viên: `admin` / `admin123`
     - Nhân viên trực cổng: `nhanvien` / `123456`

2. **Cổng thông minh (Smart Gate - Check-in & Check-out)**
   - **Mô phỏng Camera nhận diện biển số (ANPR)**: Quét giả lập khung hình camera trực tiếp hoặc nạp ảnh biển số từ máy tính.
   - **Điều khiển Barie Cổng vào / Cổng ra**: Trạng thái mở/đóng trực quan theo từng giao dịch.
   - **Vé gửi xe thông minh (QR Code)**: Tự sinh mã vé duy nhất (`SP-yyMMdd-<16 ký tự hex>`) kèm ảnh QR Code, hỗ trợ xuất/lưu ảnh PNG.
   - **Nhận diện Vé tháng tự động**: Cảnh báo xe có vé tháng còn hạn và tự động ưu tiên ô đỗ cố định (nếu có).
   - **Thanh toán**: Ghi nhận *Tiền mặt* hoặc *Chuyển khoản QR* và xuất biên lai. QR hiện là mã mô phỏng nội bộ, chưa kết nối ngân hàng hay tự xác nhận giao dịch chuyển khoản.

3. **Sơ đồ bãi đỗ xe trực quan (Interactive Smart Map)**
   - Hiển thị lưới các ô đỗ theo từng khu vực: **Khu A - Xe máy (`M01–M15`)**, **Khu B - Ô tô (`O01–O06`)**, **Khu E - Xe điện (`E01–E04`)**.
   - Phân biệt màu sắc trạng thái: *Còn trống*, *Đang sử dụng* (kèm biển số và thời gian đỗ), *Đặt trước (Vé tháng)*, *Bảo trì*.
   - Nhấp trực tiếp vào ô để nhận xe nhanh, làm thủ tục trả xe hoặc quản lý trạng thái vị trí (Admin).

4. **Tổng quan & Biểu đồ phân tích (Dashboard & Analytics)**
   - Thẻ KPI thời gian thực: Chỗ trống sẵn sàng, Xe đang gửi, Doanh thu hôm nay/tháng, Vé tháng hoạt động.
   - Biểu đồ cột doanh thu 7 ngày gần nhất và biểu đồ tròn tỷ lệ lấp đầy theo loại xe (vẽ bằng Java2D).

5. **Vé tháng, Lịch sử & Xuất báo cáo CSV**
   - Đăng ký mới, gia hạn, khóa/mở khóa vé tháng, gán ô đỗ cố định (`RESERVED`).
   - Tra cứu lịch sử đa tiêu chí (khoảng thời gian, loại xe, trạng thái, biển số/mã vé), thống kê tổng doanh thu động theo bộ lọc và xuất báo cáo CSV chuẩn UTF-8 BOM (mở trực tiếp trên Excel).

6. **Cấu hình bảng giá linh hoạt & Nhật ký hệ thống**
   - Chỉnh trực tiếp đơn giá/giờ, số phút miễn phí đầu, phụ thu qua đêm, mức trần ngày và giá vé tháng cho từng loại xe.
   - Tự động lưu nhật ký thao tác (`audit_logs`) và giao dịch SQL Server an toàn bằng JDBC Transaction + Row Lock (`UPDLOCK, ROWLOCK`).

## Kiến trúc mã nguồn

```text
src/
├── main/java/vn/edu/parking/
│   ├── ParkingApp.java          # Điểm khởi chạy ứng dụng, nạp FlatLaf & cấu hình DB
│   ├── config/                  # Cấu hình kết nối DB, ConnectionFactory & DatabaseInitializer
│   ├── model/                   # Các thực thể & DTO (Spot, Session, PricingRule, MonthlyPass, User, Stats)
│   ├── dao/                     # Truy xuất dữ liệu JDBC (SQL Server & H2 cho test)
│   ├── service/                 # Nghiệp vụ (Check-in/out transaction, tính phí, phân quyền, ANPR giả lập)
│   ├── ui/                      # Giao diện Swing hiện đại (Dashboard, SmartGate, Map, Passes, History, Admin)
│   └── util/                    # Băm mật khẩu, QR Code (ZXing), Export CSV, định dạng dữ liệu
└── test/java/vn/edu/parking/    # Unit test & Integration test (JUnit 5 + H2 In-Memory)
```

## Yêu cầu hệ thống & Cài đặt SQL Server

- **JDK 17** trở lên (bản sửa 1.0.2 kiểm thử trên JDK 21). Chỉ cần **Apache Maven 3.8+** khi build từ mã nguồn; bản ZIP có sẵn JAR không cần Maven.
- **Microsoft SQL Server 2022** bật **TCP/IP** cổng `1433` và chế độ **SQL Server and Windows Authentication mode**.

Tạo database và tài khoản trong SSMS:

```sql
CREATE DATABASE smart_parking;
GO
CREATE LOGIN parking_app WITH PASSWORD = 'YourStrongPassword_123!';
GO
USE smart_parking;
GO
CREATE USER parking_app FOR LOGIN parking_app;
ALTER ROLE db_owner ADD MEMBER parking_app;
GO
```

> Ứng dụng tự tạo/nâng cấp bảng và dữ liệu mẫu lần đầu. Bản 1.0.2 thêm `parking_mutex` và chỉ mục duy nhất cho mã vé. Nếu dữ liệu cũ có mã vé trùng, ứng dụng dừng nâng cấp và báo cần sao lưu/đối soát; không tự đổi mã vé đã in. Đã kiểm thử nâng cấp H2; chưa kiểm thử database SQL Server thực tế.

## Build, Kiểm thử và Chạy ứng dụng

Trong PowerShell tại thư mục dự án:

```powershell
# (Tùy chọn) Đặt biến môi trường hoặc cấu hình trực tiếp trên giao diện khi mở app
$env:PARKING_DB_URL = 'jdbc:sqlserver://localhost:1433;databaseName=smart_parking;encrypt=true;trustServerCertificate=true;'
$env:PARKING_DB_USER = 'parking_app'
$env:PARKING_DB_PASSWORD = 'YourStrongPassword_123!'

# Build & chạy unit/integration tests
mvn clean test package

# Hoặc nhấp đúp trực tiếp file chạy nhanh trên Windows:
#   run-app.bat   (Chạy chế độ kết nối SQL Server / Cấu hình DB)
#   run-demo.bat  (Chạy ngay chế độ Demo Offline H2)

# Hoặc chạy bằng lệnh:
java -jar target\smart-parking-1.0.2.jar
java -jar target\smart-parking-1.0.2.jar --demo
```

*(Nếu máy cài NetBeans và chưa thêm `mvn` vào `PATH`, có thể dùng trực tiếp `C:\Program Files\NetBeans-24\netbeans\java\maven\bin\mvn.cmd`.)*
