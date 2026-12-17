# Kiểm thử

## Mỗi thay đổi

```powershell
.\mvnw.cmd clean test
```

Trên Windows có thể dùng launcher chung:

```powershell
.\scripts\run.ps1 -Mode test
```

## Kịch bản bắt buộc cho lỗi hiện tại

1. Host tạo phòng có giám sát.
2. Player join bằng PIN.
3. Camera READY.
4. Camera denied/not found/đóng giữa lobby.
5. Host vẫn start được.
6. Player vào câu hỏi và nhận cảnh báo.
7. Reconnect hoặc leave không làm kẹt trạng thái.

## Kịch bản tạo/tham gia phòng

1. Chưa tải xong bộ đề hoặc database lỗi: không cho tạo phòng, có thể tải lại; vẫn nhập PIN được
   khi server còn kết nối.
2. Tạo phòng với thời lượng 1 và 15 phút; xác nhận ngoài khoảng này bị từ chối ở server.
3. PIN tham gia chỉ nhận chữ số, tối đa 6 ký tự; xác nhận PIN sai, phòng không tồn tại,
   đã bắt đầu, đầy và tài khoản đang bận đều có thông báo dễ hiểu.
4. Nhấn Enter hoặc nút tham gia chỉ gửi một yêu cầu; khi request đang xử lý, thao tác bị khóa.
5. Sao chép PIN từ lobby và dùng client thứ hai tham gia; xác nhận người chơi và số lượng
   trong lobby cập nhật cho cả host lẫn player.
6. Ngắt kết nối host ở lobby rồi đăng nhập lại trong 2 phút: phòng còn tồn tại. Không reconnect
   sau 2 phút: phòng bị hủy, player được thông báo và PIN có thể được cấp lại.
7. Mất kết nối player, reconnect trước/sau start và rời phòng chủ động; xác nhận mapping người dùng
   cùng giới hạn chỗ được giải phóng đúng.

## Kịch bản đầu hàng và kết quả

1. Ranked 1v1: đầu hàng một phía; xác nhận người đầu hàng thấy `LOSE`, đối thủ thấy `WIN`,
   cả hai vào màn kết quả và database lưu `FORFEIT`.
2. Quiz Room 1v1: đầu hàng; xác nhận kết quả hiện ngay cho cả hai người chơi.
3. Quiz Room từ 3 người: một người đầu hàng thì bị khóa trả lời/rời phòng, các người còn lại tiếp tục;
   đầu hàng đến khi còn một người thì toàn bộ người đang kết nối nhận kết quả cuối.
4. Quiz Room hết giờ tự nhiên: kiểm tra kết quả `WIN`/`LOSE`/`HÒA` và bảng xếp hạng cuối trên từng client.
5. Đầu hàng sau khi trận kết thúc không đổi kết quả; nếu lưu Ranked thất bại, client vẫn được nhận
   kết quả server và thông báo lỗi lưu trữ.

## Kịch bản feedback đáp án

1. Trong Ranked và Quiz Room, trả lời đúng: xác nhận đáp án được tô xanh/pulse và câu kế tiếp được
   server gửi ngay, không chờ 2 giây.
2. Trả lời sai: xác nhận lựa chọn sai đỏ, đáp án đúng xanh, hiệu ứng shake; câu hiện tại còn hiển thị
   đủ 2 giây rồi mới xuất hiện câu mới và bắt đầu timer mới.
3. Xác nhận thời gian toàn trận/phòng vẫn tiếp tục trôi trong khoảng feedback, hết giờ vẫn kết thúc
   theo deadline server, và câu trả lời lặp/stale không thể làm tiến câu hai lần.

## Kịch bản báo cáo Quiz Room

1. Tạo database mới hoặc chạy `sql/migrations/20261209_add_quiz_room_reports.sql` trên database cũ.
2. Host chơi kết thúc phòng và xác nhận được tự chuyển tới báo cáo; kiểm tra điểm/xếp hạng,
   số câu đã trả lời, accuracy, timeout, thời gian phản hồi và phân bố lựa chọn.
3. Lặp lại với host giám sát; host không có câu trả lời nhưng vẫn nhận thống kê của người chơi.
4. Đăng nhập lại bằng host, mở Phòng Quiz → “Xem thống kê và lịch sử”; xác nhận danh sách trận
   hiện ra nhưng chưa có chi tiết nào tự mở. Chọn một trận và xác nhận đúng report được tải.
5. Nếu host có hơn 50 report, chọn “Tải thêm trận” đến trang cuối; xác nhận không thiếu trận và
   mỗi lần chọn chỉ tải chi tiết của report tương ứng.
6. Đăng nhập tài khoản khác và thử tải UUID report của host trước; server phải trả `REPORT_NOT_FOUND`.
7. Tắt database sau khi vào trận: kết quả vẫn kết thúc, host online nhận report tạm thời và cảnh báo
   không lưu; xác nhận report đó không xuất hiện trong lịch sử sau khi tải lại.
8. Cho host mất kết nối trước khi trận kết thúc: khi report được lưu, host reconnect và mở được từ lịch sử.

Trên database đã tồn tại, chạy migration `sql/migrations/20261209_add_forfeit_end_reason.sql`
trước khi kiểm thử Ranked đầu hàng.

## Test hiệu năng

Chạy 2 client trước, ghi CPU/RAM/FPS/latency/queue depth/drop count; sau đó lặp với 6 client. Không đánh giá chỉ bằng cảm giác.

Lọc `proctor_pipeline` trong `logs/client.log*` và so sánh các stage:

- `camera-capture`, `jpeg-encode`: FPS nguồn và chi phí encode.
- `network-send`, `network-receive`: FPS, Mbps và nghẽn truyền.
- `jpeg-decode`: chi phí giải mã phía host.
- `ai-inference`: tốc độ AI và số frame bị bỏ theo latest-frame policy.

Tiêu chí cần ghi cho mỗi cấu hình: số client, Windows, CPU/RAM, camera, resolution,
FPS từng stage, `avgMs`, `maxMs`, `dropped`, độ mượt UI và false positive quan sát được.

## Baseline gần nhất

- 2026-11-15 Phase 2 UI: **135 test pass** trên JDK 21 (`mvnw -o clean test` với wrapper LF tạm),
  0 failure/error/skip, `BUILD SUCCESS`. Thêm 3 test cấu trúc cho shell Home và 5 màn hình
  Phase 2 (Login, Home, Quiz Room, Lobby, Battle) cùng selector CSS mới.
- 2026-11-15 Phase 1 UI: 132 test pass. Thêm 8 test cho theme Sakura, font, icon và dashboard.
- 2026-11-15 Phase 0/tài liệu: 124 test pass (mốc trước Phase 1).
- 2026-11-03 P2: 120 test pass trên JDK 21 (mốc lịch sử).
- Có test policy lobby cho mọi camera state, server start không phụ thuộc camera và lifecycle timeout/stale callback bằng fake camera.
- Có test Ranked trong `GameRoomTest` (tiến độ độc lập, timeout, disconnect, hòa, ghép trận)
  và `MatchRepositoryTest`/`MatchRepositoryHistoryTest` (transaction, thống kê, lịch sử).
- Có test metrics, giới hạn retry, evidence `UNKNOWN` và chất lượng frame tối/phẳng.
- 16 màn hình client được load, apply CSS và layout ở viewport 980×680.
- `UiThemeTest` kiểm tra các state bắt buộc: hover, pressed, focus, disabled,
  loading, empty, success, error, answer đúng/sai và camera warning.

## Checklist UI thủ công

1. Windows 10 và 11, scale 100% và 125%.
2. Login 880×600; authenticated 1024×680 và 1180×760.
3. Tab bằng bàn phím: focus ring luôn nhìn thấy; Enter/Space kích hoạt đúng.
4. Kiểm tra loading/empty/error/success, button disabled và text dài tiếng Việt.
5. Chuyển sidebar, trả lời đúng/sai và mở dashboard không giật hoặc che nội dung.
