package com.nihongoquest.client.ranked.battle;

import com.nihongoquest.client.ui.GameSound;
import com.nihongoquest.client.ui.UiMotion;

import com.nihongoquest.client.ClientApp;
import com.nihongoquest.client.profile.Player;
import com.nihongoquest.client.network.GameClient;
import com.nihongoquest.common.protocol.Message;
import com.nihongoquest.common.protocol.Payloads;
import com.fasterxml.jackson.databind.JsonNode;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.util.Duration;

import java.util.List;

/**
 * BattleController xử lý màn hình thi đấu (battle.fxml).
 * Chỉ hiển thị player, câu hỏi, đáp án và điểm nhận từ Server.
 * Controller không được tự tính kết quả trận đấu — Server quyết định đúng/sai và điểm.
 */
public class BattleController {

    @FXML
    private Label player1Label;

    @FXML
    private Label player2Label;

    @FXML
    private Label scoreLabel;

    @FXML
    private Label questionLabel;

    @FXML
    private Label answerFeedbackLabel;

    @FXML
    private ProgressBar timeProgressBar;

    @FXML
    private Label timeLabel;
    @FXML
    private Label matchTimeLabel;
    @FXML
    private Button forfeitButton;

    @FXML
    private Button answerAButton;

    @FXML
    private Button answerBButton;

    @FXML
    private Button answerCButton;

    @FXML
    private Button answerDButton;

    private ClientApp app;
    private GameClient gameClient;
    private String opponentUsername;
    private List<Button> answerButtons;
    private Payloads.QuestionData currentQuestion;
    private Timeline countdownTimeline;
    private long countdownStartedNanos;
    private long countdownDurationMillis;
    private long lastTickSecond = -1;
    private long matchCountdownDurationMillis;
    private long matchCountdownStartedNanos;
    private String roomId;
    private boolean finished;
    private boolean preserveFeedbackForNextQuestion;
    private PauseTransition feedbackClear;

    public void setSession(ClientApp app, GameClient gameClient, Player player,
                           String roomId, String opponentUsername, int durationSeconds) {
        this.app = app;
        this.gameClient = gameClient;
        this.opponentUsername = opponentUsername;
        this.roomId = roomId;
        this.answerButtons = List.of(
                answerAButton, answerBButton, answerCButton, answerDButton);
        player1Label.setText(player.getUsername());
        player2Label.setText(opponentUsername);
        scoreLabel.setText("0  :  0");
        questionLabel.setText("Đã ghép trận thành công - đang chuẩn bị câu hỏi");
        timeProgressBar.setProgress(0);
        timeLabel.setText("--");
        matchTimeLabel.setText(formatSeconds(durationSeconds));
        setAnswersDisabled(true);

        gameClient.setMessageHandler(message ->
                Platform.runLater(() -> handleMessage(message)));
        gameClient.setConnectionErrorHandler(error ->
                Platform.runLater(() -> {
                    stopCountdown();
                    questionLabel.setText(error);
                    timeProgressBar.setProgress(0);
                    timeLabel.setText("--");
                    setAnswersDisabled(true);
                    forfeitButton.setDisable(true);
                }));
    }

    private void setAnswersDisabled(boolean disabled) {
        answerAButton.setDisable(disabled);
        answerBButton.setDisable(disabled);
        answerCButton.setDisable(disabled);
        answerDButton.setDisable(disabled);
    }

    @FXML
    private void onAnswerSelected(ActionEvent event) {
        int answerIndex = answerButtons.indexOf(event.getSource());
        if (answerIndex < 0) {
            return;
        }
        setAnswersDisabled(true);
        try {
            gameClient.sendAnswer(currentQuestion.sessionId(), currentQuestion.attempt(),
                    currentQuestion.questionId(), currentQuestion.choices().get(answerIndex).choiceId());
        } catch (IllegalStateException | IllegalArgumentException e) {
            questionLabel.setText(e.getMessage());
        }
    }

    private void handleMessage(Message message) {
        switch (message.getType()) {
            case QUESTION -> showQuestion(message.getPayload());
            case ANSWER_RESULT -> showAnswerResult(message.getPayload());
            case SCORE_UPDATE -> showScore(message.getPayload());
            case GAME_OVER -> showGameOver(message.getPayload());
            case MATCH_ERROR -> {
                stopCountdown();
                questionLabel.setText("Không thể lưu kết quả trận đấu.");
                timeProgressBar.setProgress(0);
                timeLabel.setText("--");
                setAnswersDisabled(true);
                forfeitButton.setDisable(true);
            }
            default -> {
                // Màn Battle chỉ xử lý message gameplay.
            }
        }
    }

    @FXML
    private void onForfeit() {
        if (finished || gameClient == null) return;
        Alert confirmation = new Alert(Alert.AlertType.CONFIRMATION,
                "Bạn sẽ thua trận và đối thủ được xử thắng. Bạn có chắc muốn đầu hàng?",
                ButtonType.CANCEL, ButtonType.OK);
        confirmation.setTitle("Đầu hàng");
        confirmation.setHeaderText("Xác nhận đầu hàng");
        if (confirmation.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        forfeitButton.setDisable(true);
        try {
            gameClient.forfeitMatch();
        } catch (IllegalStateException | IllegalArgumentException error) {
            forfeitButton.setDisable(false);
            questionLabel.setText("Không gửi được yêu cầu đầu hàng: " + error.getMessage());
        }
    }

    private void showQuestion(JsonNode payload) {
        try {
            Payloads.QuestionData question = Payloads.parseQuestion(payload);
            if (!roomId.equals(question.sessionId()) || question.attempt() <= 0
                    || question.questionDurationSeconds() <= 0
                    || question.matchRemainingSeconds() <= 0
                    || question.choices() == null || question.choices().size() != 4) {
                showProtocolError();
                return;
            }
            currentQuestion = question;
            questionLabel.setText("Lượt " + question.attempt() + ": " + question.content());
            for (int i = 0; i < answerButtons.size(); i++) {
                answerButtons.get(i).setText(question.choices().get(i).content());
            }
            clearAnswerStyles();
            if (!preserveFeedbackForNextQuestion) clearAnswerFeedback();
            preserveFeedbackForNextQuestion = false;
            setAnswersDisabled(false);
            startCountdown(question.questionDurationSeconds(), question.matchRemainingSeconds());
            UiMotion.fadeIn(questionLabel);
        } catch (RuntimeException e) {
            showProtocolError();
        }
    }

    private void showAnswerResult(JsonNode payload) {
        try {
            Payloads.AnswerResult result = Payloads.parseAnswerResult(payload);
            if (currentQuestion == null || !roomId.equals(result.sessionId())
                    || result.attempt() != currentQuestion.attempt()
                    || result.questionId() != currentQuestion.questionId()) {
                return;
            }
            boolean correct = result.correct();
            int chosenIndex = choiceIndex(result.chosenChoiceId());
            int correctIndex = choiceIndex(result.correctChoiceId());
            if ((result.chosenChoiceId() != null && chosenIndex < 0) || correctIndex < 0) {
                showProtocolError();
                return;
            }
            stopCountdown();
            setAnswersDisabled(true);
            if (feedbackClear != null) {
                feedbackClear.stop();
                feedbackClear = null;
            }
            preserveFeedbackForNextQuestion = false;
            if (result.chosenChoiceId() == null) {
                timeProgressBar.setProgress(0);
                timeLabel.setText("Hết giờ");
                setAnswerFeedback("Hết giờ — đáp án đúng được tô xanh.", null);
                GameSound.play(GameSound.Effect.TIME_UP);
            } else if (!correct) {
                answerButtons.get(chosenIndex).getStyleClass().add("answer-wrong");
                UiMotion.shake(answerButtons.get(chosenIndex));
                GameSound.play(GameSound.Effect.WRONG);
                timeLabel.setText("Sai");
                setAnswerFeedback("Chưa đúng — đáp án đúng được tô xanh. Câu tiếp theo sau 2 giây.",
                        "status-error");
            } else {
                timeLabel.setText("Đúng");
                GameSound.play(GameSound.Effect.CORRECT);
                setAnswerFeedback("Chính xác!", "status-success");
                preserveFeedbackForNextQuestion = true;
                feedbackClear = new PauseTransition(Duration.millis(600));
                feedbackClear.setOnFinished(ignored -> {
                    clearAnswerFeedback();
                    feedbackClear = null;
                });
                feedbackClear.play();
            }
            answerButtons.get(correctIndex).getStyleClass().add("answer-correct");
            UiMotion.pulse(answerButtons.get(correctIndex));
        } catch (RuntimeException e) {
            showProtocolError();
        }
    }

    private void showScore(JsonNode payload) {
        try {
            Payloads.Scores scores = Payloads.parseScores(payload);
            scoreLabel.setText(scores.myScore() + "  :  " + scores.opponentScore());
        } catch (RuntimeException e) {
            showProtocolError();
        }
    }

    private void showGameOver(JsonNode payload) {
        try {
            stopCountdown();
            finished = true;
            forfeitButton.setDisable(true);
            Payloads.GameOver result = Payloads.parseGameOver(payload);
            app.showResult(result.result(), result.myScore(), result.opponentScore(),
                    opponentUsername);
        } catch (RuntimeException e) {
            showProtocolError();
        }
    }

    private void startCountdown(int questionSeconds, int matchSeconds) {
        stopCountdown();
        countdownDurationMillis = questionSeconds * 1_000L;
        countdownStartedNanos = System.nanoTime();
        lastTickSecond = -1;
        matchCountdownDurationMillis = matchSeconds * 1_000L;
        matchCountdownStartedNanos = countdownStartedNanos;
        timeProgressBar.setProgress(1);
        timeLabel.setText(questionSeconds + "s");
        matchTimeLabel.setText(formatSeconds(matchSeconds));

        countdownTimeline = new Timeline(new KeyFrame(
                Duration.millis(100), event -> updateCountdown()));
        countdownTimeline.setCycleCount(Timeline.INDEFINITE);
        countdownTimeline.play();
    }

    private void updateCountdown() {
        long elapsedMillis = (System.nanoTime() - countdownStartedNanos) / 1_000_000L;
        long remainingMillis = Math.max(0, countdownDurationMillis - elapsedMillis);
        long matchElapsedMillis = (System.nanoTime() - matchCountdownStartedNanos) / 1_000_000L;
        long matchRemainingMillis = Math.max(0, matchCountdownDurationMillis - matchElapsedMillis);
        timeProgressBar.setProgress((double) remainingMillis / countdownDurationMillis);
        long secondsLeft = (remainingMillis + 999) / 1_000;
        timeLabel.setText(secondsLeft + "s");
        if (secondsLeft > 0 && secondsLeft <= 5 && secondsLeft != lastTickSecond) {
            lastTickSecond = secondsLeft;
            GameSound.play(GameSound.Effect.TICK);
        }
        matchTimeLabel.setText(formatSeconds((int) ((matchRemainingMillis + 999) / 1_000)));
        if (remainingMillis == 0) {
            stopCountdown();
            setAnswersDisabled(true);
            timeLabel.setText("Chờ Server");
        }
    }

    private void stopCountdown() {
        if (countdownTimeline != null) {
            countdownTimeline.stop();
            countdownTimeline = null;
        }
    }

    private void clearAnswerStyles() {
        for (Button button : answerButtons) {
            button.getStyleClass().removeAll("answer-correct", "answer-wrong");
        }
    }

    private void setAnswerFeedback(String text, String semanticStyle) {
        answerFeedbackLabel.setText(text);
        answerFeedbackLabel.getStyleClass().removeAll("status-success", "status-error");
        if (semanticStyle != null) answerFeedbackLabel.getStyleClass().add(semanticStyle);
        UiMotion.fadeIn(answerFeedbackLabel);
    }

    private void clearAnswerFeedback() {
        answerFeedbackLabel.setText("");
        answerFeedbackLabel.getStyleClass().removeAll("status-success", "status-error");
    }

    private int choiceIndex(Long choiceId) {
        if (choiceId == null || currentQuestion == null) return -1;
        for (int index = 0; index < currentQuestion.choices().size(); index++) {
            if (currentQuestion.choices().get(index).choiceId() == choiceId) return index;
        }
        return -1;
    }

    private String formatSeconds(int seconds) {
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    private void showProtocolError() {
        stopCountdown();
        questionLabel.setText("Dữ liệu trận đấu không hợp lệ");
        timeProgressBar.setProgress(0);
        timeLabel.setText("--");
        setAnswersDisabled(true);
    }
}
