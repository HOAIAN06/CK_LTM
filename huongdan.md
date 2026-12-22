# Hướng dẫn Demo NihongoQuest

Yêu cầu môi trường: **JDK 21** và file cấu hình database `src/main/resources/db.properties` (tham khảo từ `src/main/resources/db.properties.example`).

---

## 1. Lệnh khởi chạy nhanh (Windows PowerShell)

Nếu PowerShell chặn chạy script `.ps1`, chạy lệnh này trước trong cửa sổ terminal hiện tại:

```powershell
Set-ExecutionPolicy -Scope Process Bypass
```

### Khởi chạy Server (mở trước)

```powershell
.\scripts\run-server.ps1
```

Hoặc dùng script tổng / Maven trực tiếp:

```powershell
.\scripts\run.ps1 -Mode server
# hoặc
.\mvnw.cmd -q -Pserver-dashboard javafx:run
```

### Khởi chạy Client (mở sau khi Server đã chạy)

Chạy trên cùng máy (`localhost:5000`):

```powershell
.\scripts\run-client.ps1
```

Hoặc dùng script tổng / Maven trực tiếp:

```powershell
.\scripts\run.ps1 -Mode client
# hoặc
.\mvnw.cmd -q javafx:run
```

Chạy Client từ máy khác trong cùng mạng LAN (thay bằng IP máy chạy Server):

```powershell
.\scripts\run.ps1 -Mode client -ServerHost 192.168.1.100 -ServerPort 5000
```

> Lưu ý: Có thể mở nhiều cửa sổ terminal để chạy **2 hoặc nhiều Client** cùng lúc trên một máy khi demo.

---

## 2. Trình tự Demo bảo vệ đồ án

1. **Khởi động Server**:
   - Chạy `.\scripts\run-server.ps1`.
   - Chờ cửa sổ **Server Dashboard** mở lên và xác nhận Server đang lắng nghe tại cổng TCP `5000` (xem địa chỉ IP LAN trên dashboard nếu demo nhiều máy).
   - Nếu Windows Firewall hỏi quyền mạng, chọn **Allow** cho mạng Private.

2. **Khởi động Client & Đăng nhập**:
   - Mở 2 cửa sổ Client (`.\scripts\run-client.ps1`).
   - Đăng nhập bằng 2 tài khoản khác nhau (hoặc đăng ký tài khoản mới trực tiếp trên giao diện).
   - Quan sát trên **Server Dashboard**: danh sách người chơi online và log gói tin TCP/JSON cập nhật realtime.

3. **Demo Đấu hạng 1v1 (Ranked)**:
   - Từ màn hình **Trang chủ**, cả 2 Client vào mục **Đấu hạng 1v1** và bấm tìm trận (cùng chế độ thời gian).
   - Server ghép cặp, gửi câu hỏi theo thời gian thực, chấm điểm, cập nhật bảng điểm và kết thúc trận (có thể demo cả trả lời đúng/sai, hết giờ hoặc **Đầu hàng**).
   - Kiểm tra kết quả trận đấu, **Bảng xếp hạng** và **Lịch sử đấu**.

4. **Demo Phòng Quiz (Quiz Room)**:
   - Client 1 vào **Phòng Quiz** → tạo phòng từ bộ đề công khai → nhận mã **PIN 6 chữ số** (có nút sao chép PIN).
   - Client 2 nhập mã PIN để vào phòng chờ (Lobby).
   - Host bấm **Bắt đầu** → trả lời câu hỏi realtime → xem bảng xếp hạng trong phòng, kết thúc trận và xem **Báo cáo phòng Quiz** dành cho Host.

5. **Demo Bộ đề, Bạn bè & Hồ sơ**:
   - **Bộ đề**: tạo/chỉnh sửa bộ đề câu hỏi và xuất bản.
   - **Bạn bè**: tìm kiếm, kết bạn, xem trạng thái online và mời đấu.
   - **Hồ sơ**: xem thống kê số trận thắng, độ chính xác và tổng điểm.
