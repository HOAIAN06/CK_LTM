package com.nihongoquest.common.protocol;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;

/** JSON payload builders/parsers shared by both TCP endpoints. */
public final class Payloads {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private Payloads() {
    }

    public static JsonNode credentials(String username, String password) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("username", username);
        node.put("password", password);
        return write(node);
    }

    public static Credentials parseCredentials(JsonNode payload) {
        JsonNode node = requireObject(payload);
        return new Credentials(requiredText(node, "username"), requiredText(node, "password"));
    }

    public static JsonNode player(long id, String username, int wins, int losses, int draws,
                                  int totalScore, int questionsAnswered, int correctAnswers) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("id", id);
        node.put("username", username);
        node.put("wins", wins);
        node.put("losses", losses);
        node.put("draws", draws);
        node.put("totalScore", totalScore);
        node.put("questionsAnswered", questionsAnswered);
        node.put("correctAnswers", correctAnswers);
        return write(node);
    }

    public static PlayerStats parsePlayer(JsonNode payload) {
        JsonNode node = requireObject(payload);
        return new PlayerStats(node.get("id").asLong(), requiredText(node, "username"),
                node.get("wins").asInt(), node.get("losses").asInt(),
                node.get("draws").asInt(), node.get("totalScore").asInt(),
                node.get("questionsAnswered").asInt(), node.get("correctAnswers").asInt());
    }

    public static JsonNode findMatch(int durationSeconds) {
        return write(new FindMatchRequest(durationSeconds));
    }

    public static FindMatchRequest parseFindMatch(JsonNode payload) {
        return fromJson(payload, FindMatchRequest.class);
    }

    public static JsonNode matchFound(String roomId, String opponent, int durationSeconds) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("roomId", roomId);
        node.put("opponent", opponent);
        node.put("durationSeconds", durationSeconds);
        return write(node);
    }

    public static MatchFound parseMatchFound(JsonNode payload) {
        JsonNode node = requireObject(payload);
        return new MatchFound(requiredText(node, "roomId"), requiredText(node, "opponent"),
                node.get("durationSeconds").asInt());
    }

    public static JsonNode question(String sessionId, int attempt, int questionDurationSeconds,
                                    int matchRemainingSeconds, long questionId,
                                    String content, List<ChoiceData> choices) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("sessionId", sessionId);
        node.put("attempt", attempt);
        node.put("questionDurationSeconds", questionDurationSeconds);
        node.put("matchRemainingSeconds", matchRemainingSeconds);
        node.put("questionId", questionId);
        node.put("content", content);
        // Explicit public DTO: no server model or answer key can be serialized here.
        node.set("choices", MAPPER.valueToTree(choices));
        return write(node);
    }

    public static QuestionData parseQuestion(JsonNode payload) {
        JsonNode node = requireObject(payload);
        return new QuestionData(requiredText(node, "sessionId"), requiredPositiveInt(node, "attempt"),
                requiredPositiveId(node, "questionId"), requiredText(node, "content"),
                MAPPER.convertValue(node.get("choices"), MAPPER.getTypeFactory()
                        .constructCollectionType(List.class, ChoiceData.class)),
                requiredPositiveInt(node, "questionDurationSeconds"),
                requiredPositiveInt(node, "matchRemainingSeconds"));
    }

    public static JsonNode answer(String sessionId, int attempt, long questionId, long choiceId) {
        if (sessionId == null || sessionId.isBlank() || attempt <= 0
                || questionId <= 0 || choiceId <= 0) {
            throw new IllegalArgumentException("Question and choice IDs must be positive");
        }
        ObjectNode node = MAPPER.createObjectNode();
        node.put("sessionId", sessionId);
        node.put("attempt", attempt);
        node.put("questionId", questionId);
        node.put("choiceId", choiceId);
        return write(node);
    }

    public static AnswerData parseAnswer(JsonNode payload) {
        JsonNode node = requireObject(payload);
        return new AnswerData(requiredText(node, "sessionId"), requiredPositiveInt(node, "attempt"),
                requiredPositiveId(node, "questionId"), requiredPositiveId(node, "choiceId"));
    }

    private static long requiredPositiveId(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
            throw new IllegalArgumentException("Payload có ID không hợp lệ: " + field);
        }
        return value.longValue();
    }

    public static JsonNode answerResult(String sessionId, int attempt, long questionId,
                                        boolean correct, Long chosenChoiceId,
                                        long correctChoiceId, int scoreAwarded) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("sessionId", sessionId);
        node.put("attempt", attempt);
        node.put("questionId", questionId);
        node.put("correct", correct);
        if (chosenChoiceId == null) node.putNull("chosenChoiceId");
        else node.put("chosenChoiceId", chosenChoiceId);
        node.put("correctChoiceId", correctChoiceId);
        node.put("scoreAwarded", scoreAwarded);
        return write(node);
    }

    private static int requiredPositiveInt(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()
                || value.intValue() <= 0) {
            throw new IllegalArgumentException("Payload có số không hợp lệ: " + field);
        }
        return value.intValue();
    }

    public static AnswerResult parseAnswerResult(JsonNode payload) {
        JsonNode node = requireObject(payload);
        JsonNode chosen = node.get("chosenChoiceId");
        return new AnswerResult(requiredText(node, "sessionId"), node.get("attempt").asInt(),
                requiredPositiveId(node, "questionId"), node.get("correct").asBoolean(),
                chosen == null || chosen.isNull() ? null : chosen.asLong(),
                requiredPositiveId(node, "correctChoiceId"), node.get("scoreAwarded").asInt());
    }

    public static JsonNode scores(int mine, int opponent) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("myScore", mine);
        node.put("opponentScore", opponent);
        return write(node);
    }

    public static Scores parseScores(JsonNode payload) {
        JsonNode node = requireObject(payload);
        return new Scores(node.get("myScore").asInt(), node.get("opponentScore").asInt());
    }

    public static JsonNode gameOver(String result, int mine, int opponent) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("result", result);
        node.put("myScore", mine);
        node.put("opponentScore", opponent);
        return write(node);
    }

    public static GameOver parseGameOver(JsonNode payload) {
        JsonNode node = requireObject(payload);
        return new GameOver(requiredText(node, "result"), node.get("myScore").asInt(),
                node.get("opponentScore").asInt());
    }

    /** Chuyển một record DTO thành JSON object để gửi qua TCP. */
    public static JsonNode toJson(Object value) {
        if (value == null) {
            throw new IllegalArgumentException("Payload không được null");
        }
        return write(value);
    }

    /** Đọc JSON object thành record DTO dùng chung giữa client và server. */
    public static <T> T fromJson(JsonNode payload, Class<T> type) {
        requireObject(payload);
        try {
            return MAPPER.treeToValue(payload, type);
        } catch (Exception e) {
            throw new IllegalArgumentException("Payload không đúng định dạng " + type.getSimpleName(), e);
        }
    }

    private static String requiredText(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual()) {
            throw new IllegalArgumentException("Payload thiếu trường " + field);
        }
        return value.textValue();
    }

    private static JsonNode requireObject(JsonNode payload) {
        if (payload == null || !payload.isObject()) {
            throw new IllegalArgumentException("Payload phải là JSON object");
        }
        return payload;
    }

    private static JsonNode write(Object value) {
        return MAPPER.valueToTree(value);
    }

    public record Credentials(String username, String password) { }
    public record PlayerStats(long id, String username, int wins, int losses, int draws,
                              int totalScore, int questionsAnswered, int correctAnswers) { }
    public record LeaderboardEntry(int rank, long userId, String username,
                                   int wins, int losses, int draws, int totalScore) { }
    public record LeaderboardData(List<LeaderboardEntry> players) { }
    public record MatchHistoryEntry(long matchId, String opponentUsername,
                                    int myScore, int opponentScore, String result,
                                    int durationSeconds, String endReason, String playedAt) { }
    public record MatchHistoryData(List<MatchHistoryEntry> matches) { }
    public record UserSearchRequest(String query) { }
    public record UserSearchItem(long userId, String username, boolean online, boolean busy) { }
    public record UserSearchData(List<UserSearchItem> users) { }
    public record FriendTarget(long userId) { }
    public record FriendRequestReply(long userId, boolean accept) { }
    public record FriendRequestItem(long userId, String username) { }
    public record FriendRequestListData(List<FriendRequestItem> requests) { }
    public record FriendItem(long userId, String username, boolean online, boolean busy) { }
    public record FriendListData(List<FriendItem> friends) { }
    public record PresenceData(long userId, boolean online, boolean busy) { }
    public record GameInviteSend(long targetUserId, String type,
                                 int durationSeconds, String roomPin) { }
    public record GameInviteReceived(String inviteId, long fromUserId, String fromUsername,
                                     String type, int durationSeconds, String roomPin,
                                     long expiresAtEpochMillis) { }
    public record GameInviteRespond(String inviteId, boolean accept) { }
    public record GameInviteStatus(String inviteId, String status) { }
    public record FindMatchRequest(int durationSeconds) { }
    public record MatchFound(String roomId, String opponent, int durationSeconds) { }
    public record ChoiceData(long choiceId, String content, int position) { }
    public record QuestionData(String sessionId, int attempt, long questionId,
                               String content, List<ChoiceData> choices,
                               int questionDurationSeconds, int matchRemainingSeconds) { }
    public record AnswerData(String sessionId, int attempt, long questionId, long choiceId) { }
    public record AnswerResult(String sessionId, int attempt, long questionId, boolean correct,
                               Long chosenChoiceId, long correctChoiceId, int scoreAwarded) { }
    public record Scores(int myScore, int opponentScore) { }
    public record GameOver(String result, int myScore, int opponentScore) { }
    public record QuizSetListRequest(String scope) { }
    public record QuizSetId(long quizSetId) { }
    public record QuizSetPublishRequest(long quizSetId, boolean published) { }
    public record QuizSetSaved(long quizSetId) { }
    public record QuizSetSummary(long id, long ownerId, String ownerUsername,
                                 String title, String description, String level,
                                 boolean published, int questionCount, boolean ownedByMe) { }
    public record QuizChoiceEdit(Long id, String content, int position, boolean correct) { }
    public record QuizQuestionEdit(Long id, String content, String explanation,
                                   List<QuizChoiceEdit> choices) { }
    public record QuizSetEdit(Long id, String title, String description, String level,
                              List<QuizQuestionEdit> questions) { }
    public record QuizSetListData(List<QuizSetSummary> items) { }
    public enum CameraStatus {
        NOT_REQUIRED, NOT_APPLICABLE, INITIALIZING, READY, DENIED,
        NOT_FOUND, FAILED, LOST, BLOCKED, STOPPED
    }
    public enum CalibrationStatus { NOT_REQUIRED, PENDING, READY, FAILED }
    public enum ProctorEventType {
        NO_FACE, MULTIPLE_FACES, LOOKING_AWAY, PHONE_DETECTED,
        CAMERA_BLOCKED, APP_FOCUS_LOST, APP_MINIMIZED
    }
    public enum ProctorSeverity { WARNING, EVIDENCE }
    public enum MediaRole { PUBLISHER, HOST_SUBSCRIBER }

    public record QuizRoomCreateRequest(long quizSetId, int durationMinutes,
                                        boolean hostPlays, boolean proctoringEnabled) { }
    public record QuizRoomJoinRequest(String pin) { }
    public record QuizRoomPinRequest(String pin) { }
    public record QuizRoomCreated(QuizLobbyData lobby) { }
    public record QuizLobbyPlayer(long userId, String username, boolean host,
                                  boolean playing, boolean connected,
                                  CameraStatus cameraStatus,
                                  CalibrationStatus calibrationStatus,
                                  int warningCount) { }
    public record QuizLobbyData(String pin, String title, String hostUsername,
                                boolean currentUserHost, boolean hostPlays,
                                boolean proctoringEnabled, boolean started, int playerCount,
                                List<QuizLobbyPlayer> members) { }
    public record QuizRoomStarted(String pin, String title, int durationSeconds,
                                  boolean playing, boolean host,
                                  boolean proctoringEnabled) { }
    public record QuizQuestionData(String sessionId, String pin, int attempt, long questionId,
                                   String content, List<ChoiceData> choices,
                                   int questionDurationSeconds, int roomRemainingSeconds) { }
    public record QuizAnswerData(String sessionId, int attempt, long questionId, long choiceId) { }
    public record QuizAnswerResult(String sessionId, int attempt, long questionId,
                                   boolean correct, Long chosenChoiceId, long correctChoiceId,
                                   int scoreAwarded, int totalScore) { }
    public record QuizLeaderboardEntry(int rank, long userId, String username,
                                       int score, int correctAnswers, boolean connected) { }
    public record QuizLeaderboardData(String pin, boolean finished,
                                      List<QuizLeaderboardEntry> entries) { }
    public record QuizForfeitData(String pin, long userId) { }
    public record QuizRoomResultData(String pin, String endReason,
                                     List<QuizLeaderboardEntry> entries,
                                     List<Long> forfeitedUserIds) {
        public QuizRoomResultData {
            entries = entries == null ? List.of() : List.copyOf(entries);
            forfeitedUserIds = forfeitedUserIds == null
                    ? List.of() : List.copyOf(forfeitedUserIds);
        }
    }
    public record QuizRoomHostReport(String reportId, String pin, String title,
                                     long startedAtEpochMillis, long finishedAtEpochMillis,
                                     int configuredDurationSeconds, int elapsedSeconds,
                                     String endReason, List<QuizRoomPlayerStats> players,
                                     List<QuizRoomQuestionStats> questions) {
        public QuizRoomHostReport {
            players = players == null ? List.of() : List.copyOf(players);
            questions = questions == null ? List.of() : List.copyOf(questions);
        }
    }
    public record QuizRoomPlayerStats(long userId, String username, int rank, int score,
                                      int questionsPresented, int answersSubmitted,
                                      int correctAnswers, int timedOut,
                                      double accuracyPercent, long averageResponseMillis,
                                      boolean forfeited, boolean connected) { }
    public record QuizRoomQuestionStats(long questionId, int position, String content,
                                        int presentations, int answersSubmitted,
                                        int correctAnswers, int incorrectAnswers,
                                        int timedOut, double accuracyPercent,
                                        long averageResponseMillis,
                                        List<QuizRoomChoiceStats> choices) {
        public QuizRoomQuestionStats {
            choices = choices == null ? List.of() : List.copyOf(choices);
        }
    }
    public record QuizRoomChoiceStats(long choiceId, int position, String content,
                                      boolean correct, int selectedCount) { }
    public record QuizRoomReportSummary(String reportId, String pin, String title,
                                        long finishedAtEpochMillis, int elapsedSeconds,
                                        int playerCount, String endReason) { }
    public record QuizRoomReportListRequest(long offset) {
        public QuizRoomReportListRequest {
            if (offset < 0) throw new IllegalArgumentException("Report history offset cannot be negative");
        }
    }
    public record QuizRoomReportListData(List<QuizRoomReportSummary> reports,
                                         long nextOffset, boolean hasMore) {
        public QuizRoomReportListData {
            reports = reports == null ? List.of() : List.copyOf(reports);
            if (nextOffset < 0) throw new IllegalArgumentException("Next report offset cannot be negative");
        }
    }
    public record QuizRoomReportRequest(String reportId) { }
    public record QuizRejoinData(QuizLobbyData lobby, boolean running,
                                 boolean playing, boolean proctoringEnabled,
                                 int remainingSeconds) { }
    public record ProctorStatusReport(String pin, CameraStatus cameraStatus,
                                      CalibrationStatus calibrationStatus, String detail,
                                      long observedAtEpochMillis) { }
    public record ProctorStatusUpdate(String pin, long userId, String username,
                                      CameraStatus cameraStatus,
                                      CalibrationStatus calibrationStatus,
                                      boolean connected, int warningCount,
                                      long serverTimeEpochMillis) { }
    public record ProctorEventReport(String pin, String eventId, ProctorEventType type,
                                     ProctorSeverity severity, long frameSequence,
                                     long occurredAtEpochMillis, int durationMillis,
                                     double confidence) { }
    public record ProctorEventData(String pin, String eventId, long userId, String username,
                                   ProctorEventType type, ProctorSeverity severity,
                                   long frameSequence, long clientOccurredAtEpochMillis,
                                   long serverReceivedAtEpochMillis, int durationMillis,
                                   double confidence, int warningCount) { }
    public record ProctorMediaSession(String pin, MediaRole role, int mediaPort,
                                      String ticket, long expiresAtEpochMillis) { }
}
