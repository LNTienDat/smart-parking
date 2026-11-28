# Smart Parking 1.0.2 — 28/11/2026

Toàn bộ mã ứng dụng và kiểm thử là Java. Giữ nguyên các bản sửa của 1.0.1, bổ sung:

1. Khóa giao dịch bằng một bản ghi `parking_mutex` trong database, dùng chung giữa nhiều kết nối/factory/máy: chống nhận trùng biển số ở các ô khác nhau và đăng ký trùng vé tháng linh hoạt. Gia hạn và trả xe đồng thời được tuần tự hóa.
2. Mã vé mới dùng 16 ký tự hex từ UUID; kiểm tra tồn tại trước khi ghi và có unique index bảo vệ database. Nếu dữ liệu cũ trùng mã vé, báo lỗi cần đối soát, không tự đổi mã đã in.
3. Chặn đổi loại ô khi còn gán cho vé tháng đang hoặc sắp có hiệu lực; vẫn cho đổi khu vực khi ô trống. Cho xóa ô không có lịch sử và chỉ còn vé hết hạn, trong một giao dịch.
4. Cổng ra cập nhật lại phí khi làm mới. Nếu phí tại lúc trả khác số tiền đang hiển thị, giao dịch bị hủy và yêu cầu người dùng xác nhận số tiền mới; không tự thu chênh lệch. Dọn lựa chọn/QR nếu xe đã được trả ở phiên khác hoặc chọn dòng hướng dẫn.
5. Từ chối biển số thiếu chữ/số hoặc chỉ có dấu. Kiểm tra ngày nghiêm ngặt, không tự đổi 31/02 thành 28/02.
6. Kiểm tra tràn số tiền trong Java khi tính phí, đăng ký hoặc gia hạn; lỗi hoàn tác toàn bộ giao dịch. Giới hạn độ dài các trường theo kích thước cột để báo lỗi dễ hiểu.
7. Quản lý tài khoản kiểm tra quyền ở AuthService và đọc lại tài khoản hiện hành; ngăn mất quản trị viên hoạt động cuối cùng, kể cả cập nhật đồng thời. Phiên bị đổi quyền/khóa cần đăng nhập lại khi làm mới; đổi database yêu cầu đăng nhập lại.
8. Đổi mật khẩu đọc bản băm mới nhất, ngăn mật khẩu cũ trong bộ nhớ ghi đè mật khẩu vừa được quản trị viên đặt lại.
9. Lưu toàn bộ bảng giá trong một transaction sau khi xác thực tất cả dòng. Không lưu một phần nếu có dòng sai. Làm mới định kỳ không ghi đè bảng giá đang nhập.
10. CSV bảo vệ văn bản có tiền tố công thức Excel; vé tháng chưa đến ngày bắt đầu hiển thị “Chưa hiệu lực”.

Kiểm chứng: **57 tests đạt**, build JAR thành công. Chạy thêm luồng giao diện Java từ JAR: khởi động demo, đăng nhập admin, tải tổng quan, nhận xe, tìm bằng mã vé, đối chiếu phí/trả xe, làm mới, đăng xuất và đăng nhập nhân viên đều đạt. Chi tiết ở `KIEM-THU-1.0.2.md` và thư mục `verification` trong ZIP phát hành.

Chưa chạy thử SQL Server thực tế; camera/barie/QR ngân hàng vẫn là mô phỏng như phiên bản trước.

---

# Smart Parking 1.0.1 — 28/11/2026

## Các lỗi đã sửa

1. Vé tháng chỉ áp dụng cho đúng loại xe. Nhập sai loại sẽ được yêu cầu chọn lại; không chiếm ô hay tạo lượt gửi.
2. Đăng ký, gia hạn và mở khóa vé kiểm tra khoảng thời gian giữ ô. Không cho hai vé giữ cùng ô trong thời hạn chồng nhau. Kiểm tra và cập nhật thực hiện cùng transaction, có khóa ô đỗ.
3. Gia hạn vé bị khóa kích hoạt lại vé và khôi phục giữ ô. Nếu ô đã thuộc khách khác, toàn bộ thao tác bị hủy: không tăng phí đã thu hay gia hạn một phần.
4. Ô giữ cho vé hết hạn tự trở lại trống khi làm mới dữ liệu hoặc nhận xe. Ô đang có xe và ô bảo trì được giữ nguyên. Vé bắt đầu trong tương lai chỉ giữ ô khi đến ngày hiệu lực.
5. So sánh, chống nhận trùng và tra cứu biển số bỏ qua khoảng trắng, dấu chấm, gạch ngang và chữ hoa/thường. Cách viết gốc vẫn được hiển thị trên vé; dữ liệu cũ cũng được so sánh theo cùng quy tắc.
6. Lịch sử/báo cáo dùng ngày trả xe đối với lượt đã hoàn tất để thống nhất với doanh thu Tổng quan. Lượt đang gửi vẫn lọc theo ngày vào. Giao diện có ghi rõ cách tính ngày.
7. Làm mới không làm mất ô đã chọn thủ công nếu ô đó vẫn còn khả dụng, kể cả khi danh sách thay đổi thứ tự. Nếu ô đã có xe hoặc đang bảo trì, lựa chọn trở về tự động.
8. Tính phí giữ cả phần giây: 60 phút 59 giây tính 2 giờ; 15 phút 59 giây vượt mức miễn phí 15 phút. Mốc đúng 60 phút và đúng 15 phút giữ kết quả tương ứng.

## Quy tắc vé tháng và các chức năng mô phỏng

- Lượt xe đã được nhận bằng vé tháng hợp lệ tiếp tục được miễn phí cho lượt đó khi vé bị khóa/hết hạn sau lúc vào. Khóa vé ngăn các lượt vào mới. Đây là chính sách được giữ từ bản trước, không tính là một trong 8 lỗi đã sửa.
- ANPR tải ảnh hiện gợi ý biển số từ **tên file**, chưa OCR nội dung ảnh.
- QR chuyển khoản là mã mô phỏng, chưa tích hợp ngân hàng. Các bản sửa không bổ sung camera thật, barie thật hay dịch vụ thanh toán.

## Phát hành và kiểm chứng

- Bản JAR: `target/smart-parking-1.0.1.jar`.
- Windows: giải nén toàn bộ bản phát hành, chạy `run-demo.bat`; cần JDK 17+, không cần Maven/SQL Server nếu JAR có sẵn.
- Bộ kiểm thử gồm unit tests tính phí, integration tests trên H2 và kiểm tra thành phần Swing ở chế độ headless. Có kiểm tra rollback và hai đăng ký đồng thời cho cùng một ô.
- Chưa xác minh tích hợp với SQL Server thật hoặc migration trên database cũ. Câu truy vấn vẫn có nhánh tương thích SQL Server; cần kiểm thử bổ sung tại môi trường triển khai đó.

Chạy kiểm thử và build:

```powershell
mvn -Djava.awt.headless=true test package
```

Khi cập nhật từ bản cũ, đóng ứng dụng cũ rồi mở lại bằng `run-demo.bat`. Ứng dụng đang chạy không tự nạp mã nguồn/JAR mới.
