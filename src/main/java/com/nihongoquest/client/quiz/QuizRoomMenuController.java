package com.nihongoquest.client.quiz;

import com.nihongoquest.client.ClientApp;
import com.nihongoquest.client.network.GameClient;
import com.nihongoquest.common.protocol.Message;
import com.nihongoquest.common.protocol.Payloads;
import com.nihongoquest.ui.Icons;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.layout.StackPane;

/** Màn hình chọn bộ đề để tạo phòng hoặc nhập PIN để tham gia. */
public class QuizRoomMenuController {
    @FXML private ComboBox<Payloads.QuizSetSummary> quizSetCombo;
    @FXML private Spinner<Integer> durationSpinner;
    @FXML private CheckBox hostPlaysCheck;
    @FXML private CheckBox proctoringCheck;
    @FXML private TextField pinField;
    @FXML private Label statusLabel;
    @FXML private Button createButton;
    @FXML private Button joinButton;
    @FXML private StackPane createIcon;
    @FXML private StackPane joinIcon;
    @FXML private Button reloadButton;

    private ClientApp app;
    private GameClient gameClient;
    private boolean quizSetsLoaded;
    private boolean quizSetRequestPending;
    private boolean requestPending;

    @FXML
    private void initialize() {
        createIcon.getChildren().setAll(Icons.icon(Icons.PLUS));
        joinIcon.getChildren().setAll(Icons.icon(Icons.KEY));
        durationSpinner.setValueFactory(
                new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 15, 3));
        durationSpinner.setEditable(false);
        quizSetCombo.setCellFactory(ignored -> summaryCell());
        quizSetCombo.setButtonCell(summaryCell());
        pinField.setTextFormatter(new TextFormatter<String>(change ->
                change.getControlNewText().matches("\\d{0,6}") ? change : null));
        pinField.textProperty().addListener((ignored, oldValue, value) -> updateButtons());
        quizSetCombo.valueProperty().addListener((ignored, oldValue, value) -> updateButtons());
        pinField.setOnAction(ignored -> onJoin());
        proctoringCheck.selectedProperty().addListener((ignored, oldValue, enabled) -> {
            if (enabled) hostPlaysCheck.setSelected(false);
            hostPlaysCheck.setDisable(enabled);
        });
    }

    public void setSession(ClientApp app, GameClient gameClient) {
        this.app = app;
        this.gameClient = gameClient;
        gameClient.setMessageHandler(message -> Platform.runLater(() -> handleMessage(message)));
        gameClient.setConnectionErrorHandler(error -> Platform.runLater(() -> {
            requestPending = false;
            quizSetRequestPending = false;
            updateButtons();
            showError("Mất kết nối tới server. Hãy kết nối lại rồi thử lại.");
        }));
        setStatus("Đang tải bộ đề công khai...");
        updateButtons();
        requestQuizSets();
    }

    @FXML
    private void onCreate() {
        if (requestPending || !quizSetsLoaded || gameClient == null || !gameClient.isConnected()) return;
        Payloads.QuizSetSummary selected = quizSetCombo.getValue();
        if (selected == null) {
            showError("Hãy chọn một bộ đề đã xuất bản.");
            return;
        }
        requestPending = true;
        updateButtons();
        setStatus("Đang tạo phòng...");
        try {
            gameClient.createQuizRoom(selected.id(), durationSpinner.getValue(),
                    hostPlaysCheck.isSelected(), proctoringCheck.isSelected());
        } catch (IllegalStateException error) {
            requestPending = false;
            updateButtons();
            showError("Không thể gửi yêu cầu tạo phòng. Hãy kiểm tra kết nối.");
        }
    }

    @FXML
    private void onJoin() {
        if (requestPending || gameClient == null || !gameClient.isConnected()) return;
        String pin = pinField.getText() == null ? "" : pinField.getText().trim();
        if (!pin.matches("\\d{6}")) {
            showError("PIN phải gồm đúng 6 chữ số.");
            return;
        }
        requestPending = true;
        updateButtons();
        setStatus("Đang vào phòng " + pin + "...");
        try {
            gameClient.joinQuizRoom(pin);
        } catch (IllegalStateException error) {
            requestPending = false;
            updateButtons();
            showError("Không thể gửi yêu cầu tham gia. Hãy kiểm tra kết nối.");
        }
    }

    @FXML
    private void onReload() {
        if (requestPending || quizSetRequestPending
                || gameClient == null || !gameClient.isConnected()) return;
        quizSetsLoaded = false;
        setStatus("Đang tải bộ đề công khai...");
        updateButtons();
        requestQuizSets();
    }

    @FXML
    private void onReports() {
        if (gameClient == null || !gameClient.isConnected()) {
            showError("Hãy kết nối tới server để xem báo cáo.");
            return;
        }
        app.showQuizRoomReports();
    }

    private void requestQuizSets() {
        if (quizSetRequestPending || gameClient == null || !gameClient.isConnected()) return;
        quizSetRequestPending = true;
        updateButtons();
        try {
            gameClient.listQuizSets("PUBLISHED");
        } catch (IllegalStateException error) {
            quizSetRequestPending = false;
            quizSetsLoaded = false;
            updateButtons();
            showError("Không thể tải bộ đề. Hãy kiểm tra kết nối và thử tải lại.");
        }
    }

    private void handleMessage(Message message) {
        switch (message.getType()) {
            case QUIZ_SET_LIST_RESULT -> {
                Payloads.QuizSetListData data = Payloads.fromJson(
                        message.getPayload(), Payloads.QuizSetListData.class);
                quizSetCombo.setItems(FXCollections.observableArrayList(data.items()));
                if (!data.items().isEmpty()) quizSetCombo.getSelectionModel().selectFirst();
                quizSetsLoaded = true;
                quizSetRequestPending = false;
                updateButtons();
                setStatus(data.items().isEmpty()
                        ? "Chưa có bộ đề published để tạo phòng."
                        : "Sẵn sàng tạo hoặc vào phòng.");
            }
            case QUIZ_ROOM_CREATED -> {
                Payloads.QuizRoomCreated created = Payloads.fromJson(
                        message.getPayload(), Payloads.QuizRoomCreated.class);
                app.showQuizLobby(created.lobby());
            }
            case QUIZ_LOBBY_UPDATE -> app.showQuizLobby(Payloads.fromJson(
                    message.getPayload(), Payloads.QuizLobbyData.class));
            case QUIZ_ERROR -> {
                requestPending = false;
                updateButtons();
                showError(QuizRoomUi.errorText(message.payloadText()));
            }
            case QUIZ_SET_ERROR -> {
                quizSetsLoaded = false;
                quizSetRequestPending = false;
                updateButtons();
                showError("Không thể tải danh sách bộ đề công khai. Hãy thử tải lại.");
            }
            default -> { }
        }
    }

    private void updateButtons() {
        boolean connected = gameClient != null && gameClient.isConnected();
        createButton.setDisable(!connected || requestPending || !quizSetsLoaded
                || quizSetCombo.getValue() == null);
        joinButton.setDisable(!connected || requestPending
                || pinField.getText() == null || pinField.getText().length() != 6);
        reloadButton.setDisable(!connected || requestPending || quizSetRequestPending);
        quizSetCombo.setDisable(!connected || requestPending || !quizSetsLoaded);
        durationSpinner.setDisable(!connected || requestPending);
        hostPlaysCheck.setDisable(!connected || requestPending || proctoringCheck.isSelected());
        proctoringCheck.setDisable(!connected || requestPending);
        pinField.setDisable(!connected || requestPending);
    }

    private ListCell<Payloads.QuizSetSummary> summaryCell() {
        return new ListCell<>() {
            @Override
            protected void updateItem(Payloads.QuizSetSummary item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null
                        : item.title() + " • " + item.level() + " • "
                        + item.questionCount() + " câu");
            }
        };
    }

    private void showError(String text) {
        statusLabel.setText(text);
        statusLabel.getStyleClass().removeAll("status-success", "status-error");
        statusLabel.getStyleClass().add("status-error");
    }

    private void setStatus(String text) {
        statusLabel.setText(text);
        statusLabel.getStyleClass().removeAll("status-success", "status-error");
    }
}
