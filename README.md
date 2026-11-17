# Smart Parking — Quản lý bãi đỗ xe

Ứng dụng Java Swing quản lý xe vào/ra, tự cấp vị trí, tính phí theo giờ, lịch sử và doanh thu. Dự án kết nối SQL Server 2022 bằng Microsoft JDBC Driver.

## Yêu cầu

- JDK 17 trở lên và Apache Maven 3.8 trở lên.
- SQL Server 2022 đang chạy, bật TCP/IP ở cổng 1433.
- Một tài khoản SQL Server Authentication có quyền tạo bảng và ghi dữ liệu trong database `smart_parking`.

## 1. Bật TCP/IP cho SQL Server

Mở **SQL Server Configuration Manager** → **SQL Server Network Configuration** → **Protocols for MSSQLSERVER** (hoặc instance bạn cài) → bật **TCP/IP**. Trong thuộc tính TCP/IP, đặt TCP Port `1433` ở IPAll nếu dùng cổng mặc định. Khởi động lại dịch vụ SQL Server sau khi đổi cấu hình. Nếu cài named instance, cần dùng đúng cổng của instance thay vì 1433.

## 2. Bật đăng nhập SQL và tạo database

Trong SSMS, kết nối bằng Windows Authentication. Bấm phải máy chủ → **Properties** → **Security** → chọn **SQL Server and Windows Authentication mode**, sau đó khởi động lại dịch vụ SQL Server.

Mở cửa sổ **New Query** trong SSMS và chạy:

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

Hãy thay mật khẩu mẫu bằng mật khẩu riêng trước khi chạy. Dùng tài khoản này cho ứng dụng; không cần nhập câu lệnh SQL ở PowerShell. `pgAdmin 4` quản lý PostgreSQL, còn SQL Server có thể quản lý bằng SSMS.

Ứng dụng tự tạo bảng `spots`, `sessions`, các chỉ mục và 20 vị trí mẫu (15 xe máy, 5 ô tô) ở lần chạy đầu.

## 3. Build và chạy trong PowerShell

Mở PowerShell mới sau khi cài Maven, rồi chạy:

```powershell
cd D:\EDU\KNNN
$env:PARKING_DB_URL = 'jdbc:sqlserver://localhost:1433;databaseName=smart_parking;encrypt=true;trustServerCertificate=true;'
$env:PARKING_DB_USER = 'parking_app'
$env:PARKING_DB_PASSWORD = 'YourStrongPassword_123!'
mvn clean package
java -jar target\smart-parking-1.0.0.jar
```

Biến môi trường chỉ áp dụng cho cửa sổ PowerShell hiện tại. Khi mở thành công, cửa sổ Swing có các tab Tổng quan, Xe đang gửi, Vị trí đỗ, Lịch sử & thống kê và Nhận xe.

## Nghiệp vụ và cấu trúc dữ liệu

- `spots` lưu mã chỗ, loại xe phù hợp và trạng thái trống/đang sử dụng.
- `sessions` lưu biển số, loại xe, chỗ đỗ, giờ vào/ra, phí và trạng thái lượt gửi.
- Nhận/trả xe dùng transaction JDBC. Khóa cập nhật trên SQL Server bảo vệ việc phân chỗ khi có thao tác đồng thời.
- Giá mẫu: xe máy 5.000 đ/giờ, ô tô 20.000 đ/giờ; làm tròn lên từng giờ, tối thiểu một giờ. Có thể sửa trong `calculateFee` ở `ParkingApp.java`.

Đây là ứng dụng quản lý bằng máy tính, chưa tích hợp cảm biến, camera, thanh toán điện tử hoặc đăng nhập/phân quyền.
