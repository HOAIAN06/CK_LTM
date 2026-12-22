# Hướng Dẫn Ôn Tập & Bảo Vệ Code Phần Giao Diện (UI) — NihongoQuest

Tài liệu này tổng hợp **đúng phạm vi giao diện (UI)** của dự án **NihongoQuest** (Java 21 + JavaFX 21 + FXML + CSS), giúp bạn:
1. Biết chính xác **thư mục & file nào thuộc phần giao diện** (bỏ qua phần backend/socket/database không cần học sâu).
2. Nắm nhanh **kiến trúc và luồng hoạt động UI** để trả lời câu hỏi lý thuyết/đọc hiểu code.
3. Xử lý nhanh các yêu cầu **sửa code giao diện trực tiếp tại chỗ** khi demo và bảo vệ.

---

## 1. Tổng Quan Công Nghệ & Kiến Trúc Giao Diện

- **Framework:** JavaFX 21 (`javafx-controls`, `javafx-fxml`), không dùng thư viện UI bên thứ 3.
- **Mô hình tổ chức:** Tách biệt rõ **View (`.fxml`)** + **Style (`.css`)** + **Controller (`.java`)**.
- **Nguyên tắc thiết kế trong project:**
  - Controller giao diện **không** tạo `Socket` trực tiếp, **không** gọi Database, **không** tự chấm điểm — chỉ hiển thị dữ liệu nhận từ `GameClient` và gửi sự kiện người dùng đi.
  - **Shell Pattern (Single Window / SPA-style):** Sau khi đăng nhập, toàn bộ các trang đều được nạp vào khung chung `authenticated-shell.fxml` (Sidebar bên trái + Header ở trên + `StackPane contentHost` ở giữa). Riêng lúc vào trận (`Battle` / `QuizBattle`), khung Sidebar và Header tự động ẩn đi để tập trung tối đa cho màn thi đấu.
  - **Design System tập trung:** Toàn bộ màu sắc khai báo bằng biến CSS (looked-up colors `-ndq-*`) ở đầu file `style.css`.

---

## 2. Bản Đồ Thư Mục & File Giao Diện Cần Nhớ

### A. Các file cốt lõi dùng chung (BẮT BUỘC NẮM CHẮC)

| Thành phần | Đường dẫn file | Vai trò |
| :--- | :--- | :--- |
| **Bộ điều phối màn hình** | `src/main/java/com/nihongoquest/client/ClientApp.java` | Điểm vào `start(Stage)`, giữ `Stage`, load toàn bộ FXML, chuyển màn hình (`showLogin`, `showHome`, `showBattle`...), gắn CSS, hiện popup lời mời (`Alert`). |
| **Khung giao diện chung (View)** | `src/main/resources/client/layout/authenticated-shell.fxml` | Layout chung sau đăng nhập: Sidebar menu trái, Header tiêu đề trên, `contentHost` ở giữa. |
| **Khung giao diện chung (Code)** | `src/main/java/com/nihongoquest/client/layout/AuthenticatedShellController.java` | Gắn icon cho menu, đổi nội dung trong `contentHost`, tô sáng nút đang chọn (`active`), ẩn/hiện Sidebar + Header khi vào trận. |
| **Danh sách Route** | `src/main/java/com/nihongoquest/client/layout/AuthenticatedRoute.java` | Enum định nghĩa các màn hình (`HOME`, `MATCHMAKING`, `BATTLE`, ...). |
| **Chặn rời trang** | `src/main/java/com/nihongoquest/client/layout/NavigationGuard.java` | Interface giúp hỏi xác nhận trước khi bấm Sidebar rời khỏi trang đang thao tác dở. |
| **CSS toàn Client** | `src/main/resources/client/shared/style.css` | Toàn bộ màu sắc (`-ndq-*`), font chữ, kiểu nút, card, bảng, màu đáp án đúng/sai (~1955 dòng). |
| **Nạp Font** | `src/main/java/com/nihongoquest/ui/FontLoader.java` | Nạp 6 file `.ttf` (`Be Vietnam Pro`, `Nunito`) trong `src/main/resources/client/fonts/` vì JavaFX CSS không hỗ trợ `@font-face`. |
| **Bộ Icon SVG** | `src/main/java/com/nihongoquest/ui/Icons.java` | Chứa mã `SVGPath` (Lucide) tạo icon vector sắc nét, đổi màu theo CSS `.nav-icon`. |
| **Hiệu ứng chuyển động** | `src/main/java/com/nihongoquest/client/ui/UiMotion.java` | Animation JavaFX (`enter`, `fadeIn`, `pulse`, `shake`, `countdown`, `rankUp`, `toastIn`...). Có cờ `enabled` để bật/tắt toàn cục. |
| **Âm thanh UI** | `src/main/java/com/nihongoquest/client/ui/GameSound.java` | Sinh âm thanh PCM bằng `javax.sound.sampled` trên thread riêng (đúng/sai/hết giờ/tick/thắng/thua). |

---

### B. Bản đồ 1-1: Màn hình ↔ FXML ↔ Controller

#### 1. Phía Client (`src/main/resources/client/` & `src/main/java/com/nihongoquest/client/`)

| Màn hình | File FXML (`src/main/resources/client/...`) | File Controller (`src/main/java/com/nihongoquest/client/...`) | Điểm UI nổi bật |
| :--- | :--- | :--- | :--- |
| **Đăng nhập / Đăng ký** | `auth/login.fxml` | `auth/LoginController.java` | Chuyển chế độ Login/Register (ẩn/hiện `confirmPasswordField`), `TitledPane` cấu hình IP/Port, hiển thị trạng thái kết nối. |
| **Trang chủ** | `home/home.fxml` | `home/HomeController.java` | Hiển thị lời chào, 3 thẻ thống kê (tỷ lệ đúng, số trận thắng, tổng điểm) và 3 nút mở chế độ chơi. |
| **Đấu hạng - Tìm trận** | `ranked/matchmaking/matchmaking.fxml` | `ranked/matchmaking/MatchmakingController.java` | Chọn thời lượng trận đấu, nút tìm trận / hủy tìm trận, trạng thái đang chờ. |
| **Đấu hạng - Thi đấu 1v1** | `ranked/battle/battle.fxml` | `ranked/battle/BattleController.java` | **Rất hay bị hỏi:** 4 nút đáp án A/B/C/D, thanh `ProgressBar` đếm ngược (`Timeline`), đổi màu CSS `answer-correct`/`answer-wrong`, rung/nảy (`UiMotion`), nút Đầu hàng (`Alert`). |
| **Đấu hạng - Kết quả** | `ranked/battle/result.fxml` | `ranked/battle/ResultController.java` | Hiển thị Thắng/Thua/Hòa, điểm số 2 bên, phát âm thanh kết quả. |
| **Phòng Quiz - Menu** | `quiz/quiz-room-menu.fxml` | `quiz/QuizRoomMenuController.java` | Tạo phòng mới hoặc nhập mã PIN tham gia phòng. |
| **Phòng Quiz - Sảnh chờ** | `quiz/quiz-lobby.fxml` | `quiz/QuizLobbyController.java` | Hiển thị mã PIN, danh sách người chơi trong phòng, phân biệt UI của Host và Người chơi. |
| **Phòng Quiz - Thi đấu** | `quiz/quiz-battle.fxml` | `quiz/QuizBattleController.java` | Hiển thị câu hỏi, đáp án, bảng xếp hạng tức thời sau mỗi câu, đếm ngược. |
| **Phòng Quiz - Thống kê** | `quiz/quiz-room-report.fxml` | `quiz/QuizRoomReportController.java` | Báo cáo kết quả trận đấu dành cho Host. |
| **Bộ đề - Danh sách** | `quiz/quiz-set-list.fxml` | `quiz/QuizSetListController.java` | Danh sách bộ câu hỏi của tôi / công khai, nút tạo/sửa/xóa. |
| **Bộ đề - Trình soạn thảo** | `quiz/quiz-set-editor.fxml` | `quiz/QuizSetEditorController.java` | Thêm/sửa/xóa câu hỏi và đáp án, chế độ chỉ đọc (`editable = false`). |
| **Bảng xếp hạng** | `leaderboard/leaderboard.fxml` | `leaderboard/LeaderboardController.java` | `TableView` Top 10 Ranked, bind dữ liệu bằng `setCellValueFactory`, nút làm mới. |
| **Lịch sử thi đấu** | `history/match-history.fxml` | `history/MatchHistoryController.java` | `TableView` lịch sử tối đa 100 trận gần nhất. |
| **Bạn bè** | `friend/friends.fxml` | `friend/FriendsController.java` | Tìm kiếm người chơi, danh sách bạn bè (online/offline), lời mời kết bạn, mời đấu. |
| **Hồ sơ cá nhân** | `profile/profile.fxml` | `profile/ProfileController.java` (+ `ProfilePresenter.java`) | Hiển thị chi tiết thông số cá nhân, tiến độ học tập. |

#### 2. Phía Server Dashboard (nếu thầy hỏi cả giao diện Server)

| Thành phần | Đường dẫn | Vai trò |
| :--- | :--- | :--- |
| **Entry point** | `src/main/java/com/nihongoquest/server/dashboard/ServerDashboardApp.java` | Khởi chạy cửa sổ JavaFX cho Server. |
| **View FXML** | `src/main/resources/server/dashboard/server-dashboard.fxml` | Giao diện bật/tắt server, bảng client đang kết nối, log hoạt động, JSON gửi/nhận. |
| **CSS** | `src/main/resources/server/dashboard/server-dashboard.css` | Style riêng cho màn hình Server Dashboard. |
| **Controller** | `src/main/java/com/nihongoquest/server/dashboard/DashboardController.java` | Cập nhật `TableView` client định kỳ 1 giây/lần bằng `Timeline`, nút Start/Stop/Copy IP/Disconnect. |

#### 3. Những thư mục KHÔNG cần học sâu (ngoài phạm vi giao diện)
- `com/nihongoquest/common/protocol/` (gói tin JSON/MessageType)
- `com/nihongoquest/client/network/` (Socket client)
- `com/nihongoquest/server/database/`, `server/network/`, `server/player/`, `server/question/`, `server/quiz/`, `server/quizroom/`, `server/ranked/`, `server/friend/`

---

## 3. Lộ Trình Học Cấp Tốc (Chỉ Cần 4 Chặng)

1. **Chặng 1 — Nắm khung xương (20 phút):**
   Đọc `ClientApp.java` + `authenticated-shell.fxml` + `AuthenticatedShellController.java`.
   *Mục tiêu:* Giải thích được cách app khởi động, chuyển màn hình, highlight menu sidebar và ẩn sidebar khi vào trận.
2. **Chặng 2 — Nắm giao diện & CSS (20 phút):**
   Đọc 160 dòng đầu của `style.css` + `FontLoader.java` + `Icons.java` + `UiMotion.java`.
   *Mục tiêu:* Biết đổi màu, đổi font, đổi bo góc/padding nút, đổi icon, chỉnh/tắt hiệu ứng trong 30 giây.
3. **Chặng 3 — Nắm 3 màn hình tiêu biểu nhất (30 phút):**
   - `login.fxml` + `LoginController.java` (Form nhập liệu, ẩn/hiện control, validate UI).
   - `battle.fxml` + `BattleController.java` (Timer `Timeline`, `ProgressBar`, đổi class CSS đúng/sai, `Alert`).
   - `leaderboard.fxml` + `LeaderboardController.java` (`TableView`, `TableColumn`, `CellValueFactory`).
4. **Chặng 4 — Thực hành sửa thử 5 bài live-coding ở Mục 5 (30 phút):**
   Tự sửa thử rồi chạy `.\scripts\run-client.ps1` kiểm tra kết quả để quen tay.

---

## 5. Kịch Bản Thầy Kêu Sửa Code Trực Tiếp Tại Chỗ (Live Coding UI)

Dưới đây là các yêu cầu sửa giao diện phổ biến nhất mà giảng viên thường đưa ra lúc bảo vệ, kèm **đúng file và vị trí cần sửa**.

### Kịch bản 1: Đổi màu chủ đạo / màu nền / bo góc nút toàn ứng dụng
- **Mở file:** `src/main/resources/client/shared/style.css`
- **Vị trí:**
  - Đổi bảng màu: Dòng `21–42` (`.root { -ndq-primary: #315A63; -ndq-bg: #F7F7F2; ... }`).
    - Ví dụ thầy kêu đổi màu chủ đạo sang xanh dương đậm: sửa `-ndq-primary: #2563EB;`, `-ndq-primary-hover: #3B82F6;`, `-ndq-primary-dark: #1D4ED8;`.
  - Đổi kiểu nút (bo góc, cỡ chữ, padding): Dòng `134–145` (`.button { -fx-background-radius: 14px; -fx-padding: 10 20 10 20; ... }`).

### Kịch bản 2: Đổi tiêu đề cửa sổ, kích thước cửa sổ mặc định hoặc tiêu đề trang
- **Mở file:** `src/main/java/com/nihongoquest/client/ClientApp.java`
- **Vị trí:**
  - Tên cửa sổ app: Dòng `67` → `primaryStage.setTitle("NihongoQuest");`
  - Kích thước cửa sổ chính: Dòng `48–51` (`AUTHENTICATED_WIDTH`, `AUTHENTICATED_HEIGHT`, `AUTHENTICATED_MIN_WIDTH`, `AUTHENTICATED_MIN_HEIGHT`).
  - Kích thước cửa sổ Login: Dòng `82–84` (`setStandaloneScene(root, 980, 650)`).
  - Tiêu đề + mô tả nhỏ (subtitle) của từng trang: Tìm hàm `showHome()`, `showLeaderboard()`, `showProfile()`, ... → sửa tham số thứ 3 và 4 trong `showInShell(root, controller, "Tiêu đề", "Mô tả", ...)`.

### Kịch bản 3: Sửa Sidebar (đổi tên menu, đổi logo, ẩn/thêm 1 nút, đổi độ rộng sidebar)
- **Mở file:**
  1. `src/main/resources/client/layout/authenticated-shell.fxml`
     - Độ rộng sidebar: Dòng `10` (`prefWidth="248" minWidth="248" maxWidth="248"`).
     - Logo/Tên thương hiệu: Dòng `14–19` (`N`, `NIHONGO`, `QUEST`, `HỌC • THI ĐẤU • TIẾN BỘ`).
     - Tên các nút menu: Dòng `24–46` (thuộc tính `text="..."`).
  2. Nếu thầy kêu **ẩn 1 nút trên sidebar**: thêm `visible="false" managed="false"` vào thẻ `<Button .../>` đó trong `authenticated-shell.fxml` (tránh xóa hẳn thẻ nếu Controller đang có `@FXML` trỏ tới nó, vì xóa thẻ sẽ làm biến `@FXML` bị `null` gây `NullPointerException` ở `applyNavigationIcons()`!).
  3. Nếu muốn **đổi icon** của nút: mở `AuthenticatedShellController.java` dòng `53–63` (`applyNavigationIcons()`), đổi hằng số `Icons.xxx`.

### Kịch bản 4: Chỉnh sửa màn hình Đăng nhập (`Login`)
- **Mở file:** `src/main/resources/client/auth/login.fxml` và `src/main/java/com/nihongoquest/client/auth/LoginController.java`
- **Các yêu cầu hay gặp:**
  - *Mở sẵn khung "Cấu hình server" ngay khi mở app:* Trong `login.fxml` dòng `54`, đổi `expanded="false"` thành `expanded="true"`.
  - *Đổi placeholder (gợi ý trong ô nhập):* Sửa thuộc tính `promptText="..."` ở dòng `67, 70, 92, 93, 96`.
  - *Đổi chữ nút / nhãn:* Sửa `text="..."` trong `login.fxml` và kiểm tra lại trong `LoginController.java` (nơi đổi mode Login ↔ Register có set lại text cho `authTitle`, `submitButton`).
  - *Thêm kiểm tra độ dài tối thiểu username/password ngay trên UI:* Mở `LoginController.java` hàm `onSubmit()`, thêm `if (username.length() < 3) { showStatus("..."); return; }`.

### Kịch bản 5: Chỉnh sửa màn hình Trang chủ (`Home`)
- **Mở file:** `src/main/resources/client/home/home.fxml` và `src/main/java/com/nihongoquest/client/home/HomeController.java`
- **Các yêu cầu hay gặp:**
  - *Đổi định dạng lời chào:* Trong `HomeController.java` dòng `47`:
    `greetingLabel.setText("XIN CHÀO, " + player.username().toUpperCase(Locale.ROOT));`
  - *Đổi chữ trên các thẻ thống kê / nút chế độ chơi:* Sửa trực tiếp trong `home.fxml`.
  - *Thêm nút chuyển nhanh sang Bảng xếp hạng / Hồ sơ:* Thêm `<Button text="..." onAction="#onOpenLeaderboard"/>` trong `home.fxml` và thêm hàm `@FXML private void onOpenLeaderboard() { app.showLeaderboard(); }` trong `HomeController.java`.

### Kịch bản 6: Chỉnh sửa màn hình Thi đấu 1v1 (`Battle`)
- **Mở file:** `src/main/resources/client/ranked/battle/battle.fxml`, `BattleController.java`, `style.css`
- **Các yêu cầu hay gặp:**
  - *Đổi màu nút đáp án đúng / sai:* Tìm `.answer-correct` và `.answer-wrong` trong `style.css` rồi đổi `-fx-background-color` / `-fx-border-color`.
  - *Thêm hiệu ứng nhấp nháy đồng hồ khi còn ≤ 5 giây:* Trong `BattleController.java` dòng `303–306`:
    ```java
    if (secondsLeft > 0 && secondsLeft <= 5 && secondsLeft != lastTickSecond) {
        lastTickSecond = secondsLeft;
        GameSound.play(GameSound.Effect.TICK);
        UiMotion.countdown(timeLabel); // Thêm dòng này!
    }
    ```
  - *Đổi chữ thông báo khi trả lời đúng/sai/hết giờ:* Trong `BattleController.java` dòng `225–248`.
  - *Đổi nội dung hộp thoại xác nhận Đầu hàng:* Trong `BattleController.java` dòng `162–166`.
  - *Hiển thị thêm prefix `A. `, `B. `, `C. `, `D. ` trước mỗi đáp án:* Trong `BattleController.java` dòng `189–191`:
    ```java
    String[] prefixes = {"A. ", "B. ", "C. ", "D. "};
    for (int i = 0; i < answerButtons.size(); i++) {
        answerButtons.get(i).setText(prefixes[i] + question.choices().get(i).content());
    }
    ```

### Kịch bản 7: Chỉnh sửa Bảng (`TableView`) — Bảng xếp hạng / Lịch sử / Server Dashboard
- **Mở file:** Ví dụ `leaderboard.fxml` + `LeaderboardController.java`
- **Các yêu cầu hay gặp:**
  - *Đổi tên tiêu đề cột:* Sửa thuộc tính `text="..."` của thẻ `<TableColumn>` trong file `.fxml`.
  - *Đổi thông báo khi bảng chưa có dữ liệu:* Trong `LeaderboardController.java` dòng `38` → `new Label("Chưa có dữ liệu xếp hạng")`.
  - *Định dạng lại giá trị hiển thị trong cột (ví dụ thêm chữ `" điểm"` hoặc `"#"` trước hạng):* Trong `initialize()` dòng `31–35`:
    ```java
    rankColumn.setCellValueFactory(row -> new SimpleStringProperty("#" + row.getValue().rank()));
    // (nhớ đổi kiểu TableColumn<..., Number> thành TableColumn<..., String> nếu trả về String)
    ```

### Kịch bản 8: Bật/tắt Animation hoặc Âm thanh
- **Tắt toàn bộ animation:** Gọi `UiMotion.setEnabled(false);` (hoặc đổi dòng `34` trong `UiMotion.java` thành `private static volatile boolean enabled = false;`).
- **Tắt âm thanh:** Đổi mặc định trong `GameSound.java` hoặc chạy với tham số `-Dnihongoquest.sound=off`.
- **Thầy kêu thêm nút Bật/Tắt âm thanh hoặc hiệu ứng trên giao diện:** Thêm 1 `ToggleButton` hoặc `CheckBox` trong `authenticated-shell.fxml` (khu vực `sidebar-footer`), trong `AuthenticatedShellController.java` gắn `onAction` gọi `GameSound.setEnabled(!GameSound.isEnabled())` và đổi text nút.

### Kịch bản 9: Chỉnh sửa giao diện Server Dashboard
- **Mở file:** `server-dashboard.fxml`, `server-dashboard.css`, `DashboardController.java`
- **Các yêu cầu hay gặp:**
  - *Đổi chu kỳ tự động làm mới bảng client (hiện là 1 giây):* `DashboardController.java` dòng `97` (`Duration.seconds(1)`).
  - *Đổi giới hạn số dòng log hiển thị:* `DashboardController.java` dòng `41–42` (`MAX_LOG_LINES`, `MAX_TRAFFIC_ENTRIES`).
  - *Đổi màu/layout dashboard:* `src/main/resources/server/dashboard/server-dashboard.css`.

---

## 6. Mẹo Tránh Lỗi "Chết Người" Khi Sửa UI Lúc Bảo Vệ

1. **Không xóa bừa thẻ có `fx:id` trong `.fxml`:** Nếu trong Controller có `@FXML private Button xyz;` mà bạn xóa `<Button fx:id="xyz"/>` trong FXML, chạy lên sẽ bị `NullPointerException`. Muốn ẩn nhanh hãy dùng `visible="false" managed="false"`.
2. **Không gõ sai tên hàm trong `onAction="#tenHam"`:** Nếu sai chính tả hoặc thiếu `@FXML` trước hàm `private` trong Controller, JavaFX sẽ báo `javafx.fxml.LoadException` ngay lúc mở màn hình.
3. **Sửa CSS không cần đoán tên class:** Hãy mở file `.fxml` của màn hình đó trước, xem thẻ đó đang dùng `styleClass="..."` là gì, rồi nhấn `Ctrl + F` tìm đúng tên class đó trong `style.css`.
4. **Cách tìm file siêu nhanh trước mặt thầy:**
   - Nhớ quy tắc đặt tên của project: màn nào thì FXML và Controller nằm cùng tên package (`auth`, `home`, `friend`, `history`, `leaderboard`, `profile`, `quiz`, `ranked/battle`, `ranked/matchmaking`, `layout`).
   - Tìm nhanh theo tên file: `Ctrl + P` (VS Code) hoặc `Ctrl + Shift + N` (IntelliJ).
   - Tìm nhanh theo chữ đang hiện trên màn hình (ví dụ `"Đấu hạng 1v1"`): `Ctrl + Shift + F` toàn project → nhảy thẳng tới đúng dòng code cần sửa!
5. **Chạy lại nhanh sau khi sửa:**
   - Chạy Client: `.\scripts\run-client.ps1`
   - Chạy Server Dashboard: `.\scripts\run-server.ps1`
   *(Lưu ý: Nếu chỉ sửa file trong `client`, không cần tắt Server đang chạy — chỉ cần tắt và mở lại Client!)*

---

## 7. Phân Công Ôn Tập & Bảo Vệ Cho Nhóm 2 Người

Để cả 2 bạn học nhanh, không bị chồng chéo nhưng vẫn cân bằng khối lượng và khớp với luồng demo thực tế (2 người thao tác song song), hãy chia như sau:

### Phần 0 — Kiến thức nền CẢ 2 NGƯỜI BẮT BUỘC NẮM (học chung 20 phút)
Dù thầy hỏi ai thì 4 kiến thức nền JavaFX này đều có thể bị hỏi ở bất kỳ màn hình nào:
1. Liên kết `.fxml` ↔ `Controller`: `fx:controller`, `fx:id`, `@FXML`, `onAction="#..."`.
2. Thứ tự chạy `initialize()` trước, `setSession(...)` sau.
3. Tại sao phải dùng `Platform.runLater(...)` khi nhận dữ liệu từ server.
4. Phân biệt `setVisible(false)` và `setManaged(false)`, và biết chỗ đổi màu token `-ndq-*` ở đầu file `style.css`.

---

### Thành viên 1 — Khung App, Đăng nhập, Đấu hạng 1v1 (Ranked) & Thống kê cá nhân
**Phạm vi phụ trách (8 màn hình + Khung Shell & CSS):**

| Nhóm | File FXML / CSS | File Java Controller / Helper |
| :--- | :--- | :--- |
| **Khung & Theme** | `client/layout/authenticated-shell.fxml`, `client/shared/style.css` | `ClientApp.java`, `AuthenticatedShellController.java`, `AuthenticatedRoute.java`, `NavigationGuard.java`, `FontLoader.java`, `Icons.java` |
| **Xác thực & Trang chủ** | `client/auth/login.fxml`, `client/home/home.fxml` | `LoginController.java`, `HomeController.java` |
| **Đấu hạng 1v1** | `client/ranked/matchmaking/matchmaking.fxml`, `client/ranked/battle/battle.fxml`, `client/ranked/battle/result.fxml` | `MatchmakingController.java`, `BattleController.java`, `ResultController.java` |
| **Cá nhân & Xếp hạng** | `client/leaderboard/leaderboard.fxml`, `client/history/match-history.fxml`, `client/profile/profile.fxml` | `LeaderboardController.java`, `MatchHistoryController.java`, `ProfileController.java`, `ProfilePresenter.java` |

- **Câu hỏi trọng tâm (ở Mục 4):** Câu 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 14, 15.
- **Kịch bản sửa code cần luyện (ở Mục 5):** Kịch bản 1, 2, 3, 4, 5, 6, 7.
- **Vai trò lúc demo:** Trình bày luồng Đăng nhập → Trang chủ → Tìm trận & Đấu 1v1 → Xem kết quả → Bảng xếp hạng / Lịch sử / Hồ sơ.

---

### Thành viên 2 — Hệ thống Phòng Quiz, Bộ đề, Bạn bè, Hiệu ứng/Âm thanh & Server Dashboard
**Phạm vi phụ trách (8 màn hình + Animation/Âm thanh):**

| Nhóm | File FXML / CSS | File Java Controller / Helper |
| :--- | :--- | :--- |
| **Hiệu ứng & Âm thanh** | *(dùng chung `style.css`)* | `UiMotion.java`, `GameSound.java`, `QuizRoomUi.java` |
| **Bạn bè & Lời mời** | `client/friend/friends.fxml` | `FriendsController.java` (+ phần `showInvite` trong `ClientApp.java`) |
| **Quản lý Bộ đề** | `client/quiz/quiz-set-list.fxml`, `client/quiz/quiz-set-editor.fxml` | `QuizSetListController.java`, `QuizSetEditorController.java` |
| **Phòng Quiz** | `client/quiz/quiz-room-menu.fxml`, `client/quiz/quiz-lobby.fxml`, `client/quiz/quiz-battle.fxml`, `client/quiz/quiz-room-report.fxml` | `QuizRoomMenuController.java`, `QuizLobbyController.java`, `QuizBattleController.java`, `QuizRoomReportController.java` |
| **Server Dashboard** | `server/dashboard/server-dashboard.fxml`, `server/dashboard/server-dashboard.css` | `ServerDashboardApp.java`, `DashboardController.java` |

- **Câu hỏi trọng tâm (ở Mục 4):** Câu 1, 2, 3, 4, 8 (`NavigationGuard` ở Editor/Lobby), 12 (`UiMotion`/`GameSound`), 15 (`TableView` ở Server Dashboard & Report).
- **Kịch bản sửa code cần luyện (ở Mục 5):** Kịch bản 1 (đổi màu), 7 (`TableView`), 8 (bật/tắt `UiMotion` & `GameSound`), 9 (Server Dashboard), và tự tập sửa chữ/nút trong `quiz-lobby.fxml`, `quiz-battle.fxml`, `friends.fxml`.
- **Vai trò lúc demo:** Bật & giới thiệu giao diện Server Dashboard → Kết bạn & gửi lời mời → Tạo/sửa bộ đề → Tạo Phòng Quiz (Host), điều khiển phòng và xem thống kê sau trận.

---

### Mẹo phối hợp khi bảo vệ 2 người
- **Học chéo 15 phút cuối:** Hai bạn tự hỏi ngược nhau 5 câu lý thuyết và ra cho nhau 2 đề sửa UI nhỏ (ví dụ: *"Đổi màu nút đăng nhập"*, *"Ẩn nút Bạn bè trên sidebar"*, *"Đổi tốc độ refresh Server Dashboard"*).
- **Lúc thầy hỏi:** Nếu câu hỏi rơi đúng phần của bạn kia, cứ tự tin nói rõ *"Phần màn hình này do bạn [Tên] phụ trách code giao diện, em xin nhường bạn trả lời chi tiết"* (khi thầy cho phép), còn câu chung về JavaFX/CSS thì ai cũng trả lời được.

