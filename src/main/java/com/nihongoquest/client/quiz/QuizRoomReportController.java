package com.nihongoquest.client.quiz;

import com.nihongoquest.client.network.GameClient;
import com.nihongoquest.common.protocol.Message;
import com.nihongoquest.common.protocol.Payloads;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Host-only history and detailed post-game statistics for Quiz Rooms. */
public class QuizRoomReportController {
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy 'lúc' HH:mm");

    @FXML private ListView<Payloads.QuizRoomReportSummary> historyList;
    @FXML private Label historyCountLabel;
    @FXML private Button loadMoreButton;
    @FXML private Label statusLabel;
    @FXML private Label databaseNotice;
    @FXML private Label emptyStateLabel;
    @FXML private Label titleLabel;
    @FXML private Label pinLabel;
    @FXML private Label endReasonLabel;
    @FXML private Label summaryLabel;
    @FXML private GridPane overviewGrid;
    @FXML private GridPane playerHeader;
    @FXML private VBox playerSection;
    @FXML private VBox playerRows;
    @FXML private VBox questionSection;
    @FXML private VBox questionCards;

    private GameClient gameClient;
    private Payloads.QuizRoomHostReport currentReport;
    private boolean currentReportLive;
    private boolean loadingHistory;
    private boolean historyRequestPending;
    private long pendingHistoryOffset;
    private long nextHistoryOffset;
    private boolean historyHasMore;

    @FXML
    private void initialize() {
        historyList.setCellFactory(ignored -> historyCell());
        historyList.setPlaceholder(new Label("Chưa có trận Quiz Room nào được lưu."));
        historyList.getSelectionModel().selectedItemProperty().addListener(
                (ignored, old, selected) -> {
                    if (loadingHistory || selected == null || gameClient == null) return;
                    setStatus("Đang mở báo cáo...");
                    try {
                        gameClient.getQuizRoomReport(selected.reportId());
                    } catch (IllegalStateException error) {
                        showDatabaseNotice("Mất kết nối máy chủ. Không tải được báo cáo đã lưu.");
                        setStatus("Kiểm tra kết nối rồi chọn báo cáo để thử lại.");
                    }
                });
        for (int i = 0; i < 4; i++) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(25);
            column.setHgrow(Priority.ALWAYS);
            overviewGrid.getColumnConstraints().add(column);
        }
        configurePlayerColumns();
        clearReport();
    }

    public void setSession(GameClient gameClient, Payloads.QuizRoomHostReport initialReport) {
        this.gameClient = gameClient;
        gameClient.setMessageHandler(message -> Platform.runLater(() -> handleMessage(message)));
        gameClient.setConnectionErrorHandler(error -> Platform.runLater(() -> {
            historyRequestPending = false;
            loadMoreButton.setDisable(false);
            showDatabaseNotice("Mất kết nối máy chủ. Báo cáo đang xem vẫn còn trên màn hình, "
                    + "nhưng không thể tải lịch sử hoặc báo cáo khác.");
            setStatus("Kết nối đã mất.");
        }));
        if (initialReport != null) displayReport(initialReport, true);
        else clearReport();
        loadHistory();
    }

    @FXML
    private void onRefresh() {
        loadHistory();
    }

    private void loadHistory() {
        if (gameClient == null || !gameClient.isConnected()) {
            showDatabaseNotice("Chưa kết nối máy chủ nên không thể tải lịch sử báo cáo.");
            setStatus("Kết nối máy chủ rồi thử tải lại.");
            return;
        }
        requestHistoryPage(0);
    }

    @FXML
    private void onLoadMore() {
        if (historyHasMore && !historyRequestPending) requestHistoryPage(nextHistoryOffset);
    }

    private void requestHistoryPage(long offset) {
        if (historyRequestPending) return;
        if (gameClient == null || !gameClient.isConnected()) {
            showDatabaseNotice("Chưa kết nối máy chủ nên không thể tải lịch sử báo cáo.");
            setStatus("Kết nối máy chủ rồi thử tải lại.");
            return;
        }
        historyRequestPending = true;
        pendingHistoryOffset = offset;
        loadMoreButton.setDisable(true);
        if (historyList.getItems().isEmpty()) {
            historyList.setPlaceholder(new Label("Đang tải lịch sử trận..."));
        }
        setStatus("Đang tải lịch sử báo cáo...");
        try {
            gameClient.listQuizRoomReports(offset);
        } catch (IllegalStateException error) {
            historyRequestPending = false;
            loadMoreButton.setDisable(false);
            showDatabaseNotice("Không gửi được yêu cầu tải lịch sử. Hãy kiểm tra kết nối máy chủ.");
            setStatus("Tải lịch sử thất bại.");
        }
    }

    private void handleMessage(Message message) {
        switch (message.getType()) {
            case QUIZ_REPORT_LIST_RESULT -> {
                Payloads.QuizRoomReportListData data = Payloads.fromJson(
                        message.getPayload(), Payloads.QuizRoomReportListData.class);
                long requestedOffset = pendingHistoryOffset;
                historyRequestPending = false;
                loadMoreButton.setDisable(false);
                clearDatabaseNotice();
                updateHistory(data, requestedOffset);
                if (historyList.getItems().isEmpty()) {
                    historyList.setPlaceholder(new Label("Chưa có trận Quiz Room nào được lưu."));
                    if (currentReport == null) {
                        showEmptyState("Chưa có báo cáo được lưu. Báo cáo chỉ xuất hiện ở đây "
                                + "sau khi một trận kết thúc và được ghi vào cơ sở dữ liệu.");
                        setStatus("Lịch sử đang trống.");
                    } else {
                        setStatus("Không có trận cũ đã lưu. Báo cáo hiện tại vẫn đang hiển thị.");
                    }
                } else {
                    if (currentReport == null) {
                        showEmptyState("Chọn một trận trong danh sách để xem thống kê chi tiết.");
                    }
                    setStatus(historyHasMore
                            ? "Đã tải " + historyList.getItems().size()
                                    + " trận. Có thể tải thêm."
                            : "Đã tải toàn bộ " + historyList.getItems().size() + " trận.");
                }
            }
            case QUIZ_REPORT_GET_RESULT -> {
                Payloads.QuizRoomHostReport report = Payloads.fromJson(
                        message.getPayload(), Payloads.QuizRoomHostReport.class);
                Payloads.QuizRoomReportSummary selected =
                        historyList.getSelectionModel().getSelectedItem();
                if (selected != null && selected.reportId().equals(report.reportId())) {
                    displayReport(report, false);
                }
            }
            case QUIZ_ROOM_HOST_REPORT -> displayReport(Payloads.fromJson(
                    message.getPayload(), Payloads.QuizRoomHostReport.class), true);
            case QUIZ_REPORT_ERROR -> {
                historyRequestPending = false;
                loadMoreButton.setDisable(false);
                handleReportError(message.payloadText());
            }
            default -> { }
        }
    }

    private void updateHistory(Payloads.QuizRoomReportListData data, long requestedOffset) {
        Payloads.QuizRoomReportSummary selected =
                historyList.getSelectionModel().getSelectedItem();
        String selectedId = selected == null ? null : selected.reportId();
        loadingHistory = true;
        if (requestedOffset == 0) {
            historyList.setItems(FXCollections.observableArrayList(data.reports()));
        } else {
            historyList.getItems().addAll(data.reports());
        }
        if (selectedId != null) {
            historyList.getItems().stream()
                    .filter(item -> selectedId.equals(item.reportId()))
                    .findFirst().ifPresent(historyList.getSelectionModel()::select);
        }
        loadingHistory = false;
        nextHistoryOffset = data.nextOffset();
        historyHasMore = data.hasMore();
        loadMoreButton.setVisible(historyHasMore);
        loadMoreButton.setManaged(historyHasMore);
        historyCountLabel.setText("Đang hiển thị " + historyList.getItems().size() + " trận");
    }

    private void displayReport(Payloads.QuizRoomHostReport report, boolean live) {
        currentReport = report;
        currentReportLive = live;
        hideEmptyState();
        overviewGrid.setVisible(true);
        overviewGrid.setManaged(true);
        playerSection.setVisible(true);
        playerSection.setManaged(true);
        questionSection.setVisible(true);
        questionSection.setManaged(true);
        titleLabel.setText(report.title());
        pinLabel.setText("PIN " + report.pin());
        endReasonLabel.setText(endReasonText(report.endReason()));
        summaryLabel.setText("Kết thúc " + formatDate(report.finishedAtEpochMillis())
                + "  •  Thời lượng " + formatDuration(report.elapsedSeconds())
                + " / giới hạn " + formatDuration(report.configuredDurationSeconds()));
        renderOverview(report);
        renderPlayers(report.players());
        renderQuestions(report.questions());
        clearDatabaseNotice();
        setStatus(live
                ? "Báo cáo trận đấu đã sẵn sàng."
                : "Đang xem báo cáo trận PIN " + report.pin() + ".");
    }

    private void renderOverview(Payloads.QuizRoomHostReport report) {
        int submitted = report.players().stream()
                .mapToInt(Payloads.QuizRoomPlayerStats::answersSubmitted).sum();
        int correct = report.players().stream()
                .mapToInt(Payloads.QuizRoomPlayerStats::correctAnswers).sum();
        int incorrect = Math.max(0, submitted - correct);
        int timedOut = report.players().stream()
                .mapToInt(Payloads.QuizRoomPlayerStats::timedOut).sum();
        int unanswered = report.players().stream()
                .mapToInt(this::unansweredCount).sum();
        int questionsShown = report.players().stream()
                .mapToInt(Payloads.QuizRoomPlayerStats::questionsPresented).sum();
        double accuracy = submitted == 0 ? 0 : correct * 100.0 / submitted;
        overviewGrid.getChildren().clear();
        overviewGrid.add(kpiCard("NGƯỜI CHƠI", Integer.toString(report.players().size()),
                "Có tham gia trận"), 0, 0);
        overviewGrid.add(kpiCard("LƯỢT CÂU HỎI", Integer.toString(questionsShown),
                report.questions().size() + " câu khác nhau trong bộ đề"), 1, 0);
        overviewGrid.add(kpiCard("CÂU ĐÃ TRẢ LỜI", formatNumber(submitted),
                correct + " đúng  •  " + incorrect + " sai  •  " + timedOut
                        + " hết giờ  •  " + unanswered + " chưa trả lời"), 2, 0);
        overviewGrid.add(kpiCard("ĐỘ CHÍNH XÁC", formatPercent(accuracy),
                "Số đúng / số đã trả lời"), 3, 0);
    }

    private void configurePlayerColumns() {
        double[] widths = {27, 12, 16, 15, 13, 17};
        for (double width : widths) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(width);
            column.setHgrow(Priority.ALWAYS);
            playerHeader.getColumnConstraints().add(column);
        }
        String[] headings = {"NGƯỜI CHƠI", "ĐIỂM", "ĐÚNG / TRẢ LỜI",
                "CHÍNH XÁC", "T.B. PHẢN HỒI", "CHƯA TRẢ LỜI / HẾT GIỜ"};
        for (int i = 0; i < headings.length; i++) {
            Label heading = new Label(headings[i]);
            heading.getStyleClass().add("report-column-heading");
            heading.setWrapText(true);
            playerHeader.add(heading, i, 0);
        }
    }

    private void renderPlayers(List<Payloads.QuizRoomPlayerStats> players) {
        playerRows.getChildren().clear();
        for (Payloads.QuizRoomPlayerStats player : players) {
            GridPane row = new GridPane();
            row.getStyleClass().add("report-player-row");
            row.setAlignment(Pos.CENTER_LEFT);
            row.setHgap(8);
            double[] widths = {27, 12, 16, 15, 13, 17};
            for (double width : widths) {
                ColumnConstraints column = new ColumnConstraints();
                column.setPercentWidth(width);
                column.setHgrow(Priority.ALWAYS);
                row.getColumnConstraints().add(column);
            }
            VBox identity = new VBox(4);
            HBox nameLine = new HBox(7);
            nameLine.setAlignment(Pos.CENTER_LEFT);
            Label rank = new Label("#" + player.rank());
            rank.getStyleClass().add("report-rank");
            Label name = new Label(player.username());
            name.getStyleClass().add("report-player-name");
            name.setWrapText(true);
            nameLine.getChildren().addAll(rank, name);
            Label state = new Label(playerStateText(player));
            state.getStyleClass().addAll("report-player-state",
                    player.forfeited() ? "report-state-warning" : "report-state-neutral");
            identity.getChildren().addAll(nameLine, state);

            Label score = valueLabel(formatNumber(player.score()), "report-score");
            Label answers = valueLabel(player.correctAnswers() + " / " + player.answersSubmitted(),
                    "report-cell-value");
            VBox accuracy = new VBox(4);
            Label accuracyValue = valueLabel(formatPercent(player.accuracyPercent()),
                    "report-cell-value");
            ProgressBar accuracyBar = new ProgressBar(
                    Math.max(0, Math.min(1, player.accuracyPercent() / 100.0)));
            accuracyBar.getStyleClass().add("report-progress");
            accuracyBar.setMaxWidth(Double.MAX_VALUE);
            accuracy.getChildren().addAll(accuracyValue, accuracyBar);
            Label average = valueLabel(formatResponseTime(player.averageResponseMillis()),
                    "report-cell-value");
            Label unanswered = valueLabel(unansweredCount(player) + " / " + player.timedOut(),
                    "report-cell-value");

            row.add(identity, 0, 0);
            row.add(score, 1, 0);
            row.add(answers, 2, 0);
            row.add(accuracy, 3, 0);
            row.add(average, 4, 0);
            row.add(unanswered, 5, 0);
            playerRows.getChildren().add(row);
        }
        if (players.isEmpty()) playerRows.getChildren().add(
                emptyLabel("Không có dữ liệu người chơi trong báo cáo này."));
    }

    private void renderQuestions(List<Payloads.QuizRoomQuestionStats> questions) {
        questionCards.getChildren().clear();
        for (Payloads.QuizRoomQuestionStats question : questions) {
            VBox card = new VBox(12);
            card.getStyleClass().add("report-question-card");

            HBox heading = new HBox(12);
            heading.setAlignment(Pos.CENTER_LEFT);
            Label number = new Label("CÂU " + question.position());
            number.getStyleClass().add("report-question-number");
            Label prompt = new Label(question.content());
            prompt.getStyleClass().add("report-question-prompt");
            prompt.setWrapText(true);
            HBox.setHgrow(prompt, Priority.ALWAYS);
            Label accuracy = new Label(formatPercent(question.accuracyPercent()));
            accuracy.getStyleClass().add("report-question-accuracy");
            heading.getChildren().addAll(number, prompt, accuracy);

            Label counts = new Label("Đúng " + question.correctAnswers()
                    + "  •  Sai " + question.incorrectAnswers()
                    + "  •  Hết giờ " + question.timedOut()
                    + "  •  Chưa trả lời " + questionUnansweredCount(question)
                    + "  •  Đã trả lời " + question.answersSubmitted()
                    + " / " + question.presentations()
                    + " lượt hiển thị"
                    + "  •  T.B. phản hồi " + formatResponseTime(question.averageResponseMillis()));
            counts.getStyleClass().add("report-question-meta");
            counts.setWrapText(true);
            card.getChildren().addAll(heading, counts);

            if (!question.choices().isEmpty()) {
                Label distributionTitle = new Label("PHÂN BỐ LỰA CHỌN");
                distributionTitle.getStyleClass().add("report-distribution-title");
                card.getChildren().add(distributionTitle);
                for (Payloads.QuizRoomChoiceStats choice : question.choices()) {
                    card.getChildren().add(choiceRow(choice, question.answersSubmitted()));
                }
            }
            questionCards.getChildren().add(card);
        }
        if (questions.isEmpty()) questionCards.getChildren().add(
                emptyLabel("Không có dữ liệu câu hỏi trong báo cáo này."));
    }

    private Node choiceRow(Payloads.QuizRoomChoiceStats choice, int totalAnswers) {
        HBox row = new HBox(10);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("report-choice-row");
        Label text = new Label(choice.content());
        text.setWrapText(true);
        text.getStyleClass().add("report-choice-text");
        text.setMinWidth(120);
        text.setPrefWidth(230);
        HBox.setHgrow(text, Priority.ALWAYS);
        ProgressBar bar = new ProgressBar(totalAnswers == 0 ? 0
                : Math.max(0, Math.min(1, choice.selectedCount() / (double) totalAnswers)));
        bar.getStyleClass().add(choice.correct()
                ? "report-progress-correct" : "report-progress");
        HBox.setHgrow(bar, Priority.ALWAYS);
        bar.setMaxWidth(Double.MAX_VALUE);
        Label count = new Label(choice.selectedCount() + "  •  "
                + formatPercent(totalAnswers == 0 ? 0
                        : choice.selectedCount() * 100.0 / totalAnswers));
        count.getStyleClass().add("report-choice-count");
        Label answerTag = new Label(choice.correct() ? "ĐÁP ÁN ĐÚNG" : "");
        answerTag.getStyleClass().add("report-correct-tag");
        row.getChildren().addAll(text, bar, count, answerTag);
        return row;
    }

    private Node kpiCard(String title, String value, String detail) {
        VBox card = new VBox(7);
        card.getStyleClass().add("report-kpi-card");
        Label heading = new Label(title);
        heading.getStyleClass().add("report-kpi-heading");
        Label metric = new Label(value);
        metric.getStyleClass().add("report-kpi-value");
        Label caption = new Label(detail);
        caption.getStyleClass().add("report-kpi-detail");
        caption.setWrapText(true);
        card.getChildren().addAll(heading, metric, caption);
        return card;
    }

    private void handleReportError(String code) {
        String detail = switch (code) {
            case "REPORT_STORAGE_UNAVAILABLE" ->
                    "Máy chủ chưa cấu hình nơi lưu báo cáo. Báo cáo hiện tại chỉ xem được trong phiên này.";
            case "DATABASE_ERROR" ->
                    "Không tải được lịch sử hoặc lưu báo cáo. Báo cáo trực tiếp trên màn hình vẫn xem được; "
                            + "hãy kiểm tra kết nối PostgreSQL và chạy migration "
                            + "sql/migrations/20261209_add_quiz_room_reports.sql.";
            case "REPORT_NOT_FOUND" ->
                    "Không tìm thấy báo cáo đã chọn. Báo cáo có thể chưa được lưu hoặc không thuộc host này.";
            case "BAD_REQUEST" -> "Yêu cầu mở báo cáo không hợp lệ.";
            default -> "Không thể tải báo cáo (" + code + ").";
        };
        showDatabaseNotice(detail);
        if (historyList.getItems().isEmpty()) {
            historyList.setPlaceholder(new Label("Không tải được lịch sử. Hãy bấm Tải lại."));
        }
        if (currentReport == null) {
            showEmptyState("Không thể tải lịch sử. Sau khi xác định database và migration, "
                    + "bấm Tải lại để thử lần nữa.");
        }
        setStatus(currentReport == null
                ? "Không thể tải báo cáo."
                : currentReportLive
                        ? "Báo cáo trực tiếp vẫn xem được; lỗi lưu trữ không làm mất dữ liệu trên màn hình."
                        : "Báo cáo đang xem vẫn được giữ nguyên; yêu cầu tải thêm dữ liệu thất bại.");
    }

    private String playerStateText(Payloads.QuizRoomPlayerStats player) {
        if (player.forfeited()) return "Đã đầu hàng";
        if (!player.connected()) return "Mất kết nối khi trận kết thúc";
        return "Hoàn thành trận";
    }

    private int unansweredCount(Payloads.QuizRoomPlayerStats player) {
        return Math.max(0, player.questionsPresented()
                - player.answersSubmitted() - player.timedOut());
    }

    private int questionUnansweredCount(Payloads.QuizRoomQuestionStats question) {
        return Math.max(0, question.presentations()
                - question.answersSubmitted() - question.timedOut());
    }

    private String endReasonText(String reason) {
        return switch (reason == null ? "" : reason) {
            case "TIME_LIMIT" -> "HẾT THỜI GIAN";
            case "FORFEIT" -> "KẾT THÚC DO ĐẦU HÀNG";
            default -> "ĐÃ KẾT THÚC";
        };
    }

    private ListCell<Payloads.QuizRoomReportSummary> historyCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(Payloads.QuizRoomReportSummary item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.title() + " • PIN " + item.pin()
                        + " • " + formatDate(item.finishedAtEpochMillis())
                        + " • " + item.playerCount() + " người");
            }
        };
    }

    private void clearReport() {
        currentReport = null;
        currentReportLive = false;
        titleLabel.setText("Chọn một báo cáo để xem");
        pinLabel.setText("");
        endReasonLabel.setText("");
        summaryLabel.setText("");
        overviewGrid.getChildren().clear();
        overviewGrid.setVisible(false);
        overviewGrid.setManaged(false);
        playerSection.setVisible(false);
        playerSection.setManaged(false);
        questionSection.setVisible(false);
        questionSection.setManaged(false);
        playerRows.getChildren().clear();
        questionCards.getChildren().clear();
        showEmptyState("Chọn một trận trong danh sách lịch sử để xem tổng quan, xếp hạng "
                + "và phân tích câu trả lời.");
    }

    private void showEmptyState(String text) {
        emptyStateLabel.setText(text);
        emptyStateLabel.setVisible(true);
        emptyStateLabel.setManaged(true);
    }

    private void hideEmptyState() {
        emptyStateLabel.setVisible(false);
        emptyStateLabel.setManaged(false);
    }

    private void showDatabaseNotice(String text) {
        databaseNotice.setText(text);
        databaseNotice.setVisible(true);
        databaseNotice.setManaged(true);
    }

    private void clearDatabaseNotice() {
        databaseNotice.setText("");
        databaseNotice.setVisible(false);
        databaseNotice.setManaged(false);
    }

    private void setStatus(String text) {
        statusLabel.setText(text);
    }

    private static Label valueLabel(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        label.setWrapText(true);
        return label;
    }

    private static Label emptyLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("report-empty-state");
        label.setWrapText(true);
        return label;
    }

    private static String formatDate(long epochMillis) {
        return DATE_FORMAT.format(Instant.ofEpochMilli(epochMillis)
                .atZone(ZoneId.systemDefault()));
    }

    private static String formatDuration(int seconds) {
        if (seconds < 60) return seconds + " giây";
        return seconds / 60 + " phút" + (seconds % 60 == 0
                ? "" : " " + seconds % 60 + " giây");
    }

    private static String formatResponseTime(long millis) {
        if (millis <= 0) return "—";
        return String.format(Locale.ROOT, "%.2f giây", millis / 1000.0);
    }

    private static String formatPercent(double percent) {
        return String.format(Locale.ROOT, "%.1f%%", percent);
    }

    private static String formatNumber(int number) {
        return String.format(Locale.forLanguageTag("vi-VN"), "%,d", number);
    }
}
