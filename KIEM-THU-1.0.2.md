# Kết quả kiểm thử Smart Parking 1.0.2 — 28/11/2026

Mã ứng dụng và kiểm thử đều viết bằng Java, sử dụng Java 17+, Swing, JDBC và JUnit 5. Build trên JDK 21.0.12.1, Maven 3.10.2.

## Kết quả tự động

`mvn package -Djava.awt.headless=true`: **57 tests, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS**.

| Bộ kiểm thử | Số ca |
|---|---:|
| PricingServiceTest | 6 |
| ParkingServiceIntegrationTest | 6 |
| ParkingRegressionTest | 15 |
| AdditionalRegressionTest | 30 |

Các cơ sở dữ liệu kiểm thử là H2 riêng biệt trong bộ nhớ; không sửa dữ liệu SQL Server trên máy.

Kiểm tra bổ sung từ **JAR phát hành** bằng `verification/ReleaseSmoke.java` trên giao diện Swing thực tế: khởi động H2 demo, đăng nhập admin, tải Tổng quan, nhận xe, tra cứu bằng mã vé, lấy số tiền đang hiển thị để trả xe, làm mới xóa xe đã trả, đăng xuất và đăng nhập nhân viên đều đạt. Kết quả: `RELEASE SMOKE SUCCESS`. Công cụ tự đóng đúng tiến trình kiểm thử, không đóng ứng dụng khác đang mở.

Chạy lại luồng này từ thư mục đã giải nén (cần JDK 17+ có trình biên dịch Java):

```powershell
java -Djava.awt.headless=false -cp target/smart-parking-1.0.2.jar verification/ReleaseSmoke.java
```

## Các tình huống đã xác nhận sửa được

1. Không đổi loại ô đang gán cho vé tháng còn hạn hoặc chưa đến ngày hiệu lực; vẫn cho sửa khu vực nếu ô trống. Vé đúng loại vẫn nhận xe được.
2. Nhiều kết nối/factory nhận cùng biển số khác dấu phân cách vào các ô khác nhau: chỉ một lượt thành công. Đăng ký vé tháng linh hoạt đồng thời không tạo vé chồng hạn cho cùng biển số.
3. Gia hạn đồng thời không mất tháng hoặc phí đã thu. Trả xe đồng thời chỉ ghi nhận một lần.
4. Mã vé mới dài hơn; kiểm tra tồn tại trong giao dịch và chỉ mục unique chặn trùng tại database. Nâng cấp lặp lại được; dữ liệu cũ trùng mã dừng nâng cấp, không viết lại mã vé.
5. Phí vượt mốc giờ hoặc đổi bảng giá sau khi hiển thị: hủy lần xác nhận cũ, giữ xe/ô và doanh thu nguyên trạng, hiển thị phí mới để người dùng xác nhận lại.
6. Làm mới cổng ra cập nhật phí cho cả xe tra cứu bằng ô tìm kiếm; xóa lựa chọn nếu lượt đã kết thúc; chọn dòng hướng dẫn không giữ xe cũ.
7. Từ chối biển số chỉ có dấu, toàn chữ hoặc toàn số. Ngày như 31/02/2026, 29/02/2025 bị từ chối; ngày nhuận hợp lệ và định dạng ISO vẫn dùng được.
8. Chặn tràn số tiền khi tính phí, đăng ký và cộng dồn gia hạn; giao dịch thất bại không ghi phí âm hoặc gia hạn một phần.
9. Nhân viên không gọi được các thao tác quản lý tài khoản ở service. Tài khoản bị khóa/hạ quyền mất quyền quản lý; không hạ quyền quản trị viên hoạt động cuối cùng, kể cả cập nhật đồng thời.
10. Đổi mật khẩu cá nhân kiểm tra mật khẩu mới nhất trong database, không chấp nhận bản băm cũ còn trong phiên sau khi quản trị viên đặt lại mật khẩu.
11. Lưu nhiều dòng bảng giá trong cùng giao dịch; dòng sai không làm lưu một phần. Làm mới định kỳ không ghi đè giá đang nhập.
12. Giới hạn tên, điện thoại, ghi chú, khu vực theo kích thước cột, báo lỗi trước khi ghi dữ liệu. Xóa ô chỉ có vé đã hết hạn được; không làm mất lịch sử xe.
13. CSV bảo vệ văn bản bắt đầu bằng ký tự công thức của Excel. Vé có ngày bắt đầu trong tương lai hiển thị “Chưa hiệu lực”.

Các lỗi đã sửa trong 1.0.1 tiếp tục được kiểm thử, gồm phân loại vé tháng, tranh chấp giữ ô, hoàn tác gia hạn, giải phóng giữ ô hết hạn, chuẩn hóa biển số, đối chiếu doanh thu theo ngày trả, giữ ô chọn thủ công và làm tròn phí theo giây.

## Giới hạn kiểm chứng

- Kiểm thử giao dịch và nâng cấp database chạy trên H2. Nhánh SQL Server chưa được chạy với máy chủ SQL Server thực tế.
- ANPR tải ảnh lấy gợi ý từ tên file; camera, barie và QR thanh toán vẫn là mô phỏng.
- Demo H2 trong bộ nhớ mất thay đổi khi tắt ứng dụng; đây là đặc điểm của chế độ demo.
- Lượt đã nhận bằng vé tháng hợp lệ vẫn được kiểm tra lại vé tháng tại lúc xe ra; nếu vé hết hạn/bị khóa sau lúc vào thì thu phí như vé lượt.
- Chưa phát hiện lỗi khác trong phạm vi các ca trên; kết quả này không phải cam kết mọi tình huống đều không có lỗi.

Để chạy: đóng bản cũ, giải nén toàn bộ `smart-parking-fixed-1.0.2.zip`, mở `run-demo.bat`, đăng nhập `admin/admin123` hoặc `nhanvien/123456`. Cần JDK 17+; ZIP chứa sẵn JAR, không cần Maven hay cài SQL Server.
