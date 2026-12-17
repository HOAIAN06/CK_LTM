package com.nihongoquest.server.quizroom;

import com.nihongoquest.common.protocol.Message;
import com.nihongoquest.common.protocol.MessageType;
import com.nihongoquest.common.protocol.Payloads;
import com.nihongoquest.server.network.ClientHandler;
import com.nihongoquest.server.question.Choice;
import com.nihongoquest.server.question.Question;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.time.Duration;
import java.util.function.LongSupplier;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static com.nihongoquest.common.logging.RuntimeLog.maskPin;

/** Phòng Quiz trong RAM: lobby chung, tiến độ câu hỏi riêng cho từng người chơi. */
public class QuizRoom {
    private static final Logger LOGGER = Logger.getLogger(QuizRoom.class.getName());
    static final int MIN_PLAYERS = 2;
    static final int MAX_PLAYERS = 20;
    static final int MAX_HD_PROCTORED_PLAYERS = 6;
    static final int QUESTION_SECONDS = 30;
    static final int INCORRECT_ANSWER_FEEDBACK_SECONDS = 2;
    static final Duration HOST_RECONNECT_GRACE = Duration.ofMinutes(2);

    private enum State { LOBBY, RUNNING, FINISHED }

    private final String pin;
    private final long hostId;
    private final String title;
    private final boolean hostPlays;
    private final boolean proctoringEnabled;
    private final int durationSeconds;
    private final List<Question> questions;
    private final ScheduledExecutorService scheduler;
    private final LongSupplier nanoTime;
    private final Consumer<QuizRoom> finishedCallback;
    private final Consumer<Payloads.QuizRoomHostReport> reportCallback;
    private final Duration hostReconnectGrace;
    private final Map<Long, PlayerState> members = new LinkedHashMap<>();
    private final Map<Long, QuestionAggregate> questionAggregates = new LinkedHashMap<>();

    private State state = State.LOBBY;
    private long roomDeadlineNanos;
    private long startedAtNanos;
    private long startedAtEpochMillis;
    private ScheduledFuture<?> roomTimeout;
    private ScheduledFuture<?> hostReconnectTimeout;

    QuizRoom(String pin, ClientHandler host, String title, boolean hostPlays,
             boolean proctoringEnabled,
             int durationSeconds, List<Question> questions,
             ScheduledExecutorService scheduler, LongSupplier nanoTime,
             Consumer<QuizRoom> finishedCallback) {
        this(pin, host, title, hostPlays, proctoringEnabled, durationSeconds, questions,
                scheduler, nanoTime, HOST_RECONNECT_GRACE, finishedCallback, ignored -> { });
    }

    private int activePlayerCount() {
        return (int) members.values().stream()
                .filter(member -> member.playing && !member.left && !member.forfeited).count();
    }

    private List<Long> forfeitedUserIds() {
        return members.values().stream().filter(member -> member.forfeited)
                .map(member -> member.userId).toList();
    }

    QuizRoom(String pin, ClientHandler host, String title, boolean hostPlays,
             boolean proctoringEnabled,
             int durationSeconds, List<Question> questions,
             ScheduledExecutorService scheduler, LongSupplier nanoTime,
             Duration hostReconnectGrace, Consumer<QuizRoom> finishedCallback) {
        this(pin, host, title, hostPlays, proctoringEnabled, durationSeconds, questions,
                scheduler, nanoTime, hostReconnectGrace, finishedCallback, ignored -> { });
    }

    QuizRoom(String pin, ClientHandler host, String title, boolean hostPlays,
             boolean proctoringEnabled,
             int durationSeconds, List<Question> questions,
             ScheduledExecutorService scheduler, LongSupplier nanoTime,
             Duration hostReconnectGrace, Consumer<QuizRoom> finishedCallback,
             Consumer<Payloads.QuizRoomHostReport> reportCallback) {
        this.pin = pin;
        this.hostId = host.getPlayerId();
        this.title = title;
        this.hostPlays = hostPlays;
        this.proctoringEnabled = proctoringEnabled;
        this.durationSeconds = durationSeconds;
        this.questions = List.copyOf(questions);
        this.scheduler = scheduler;
        this.nanoTime = nanoTime;
        if (hostReconnectGrace == null || hostReconnectGrace.isNegative()
                || hostReconnectGrace.isZero()) {
            throw new IllegalArgumentException("Host reconnect grace must be positive");
        }
        this.hostReconnectGrace = hostReconnectGrace;
        this.finishedCallback = finishedCallback;
        this.reportCallback = reportCallback;
        for (int index = 0; index < this.questions.size(); index++) {
            Question question = this.questions.get(index);
            questionAggregates.put(question.getId(), new QuestionAggregate(question, index + 1));
        }
        PlayerState hostState = new PlayerState(hostId, host.getUsername(), true, hostPlays, host,
                proctoringEnabled ? Payloads.CameraStatus.NOT_APPLICABLE
                        : Payloads.CameraStatus.NOT_REQUIRED,
                Payloads.CalibrationStatus.NOT_REQUIRED);
        members.put(hostId, hostState);
        host.setCurrentQuizRoom(this);
    }

    synchronized void join(ClientHandler client) {
        PlayerState existing = members.get(client.getPlayerId());
        if (existing != null && !existing.left) {
            existing.client = client;
            client.setCurrentQuizRoom(this);
            sendLobbyToAll();
            return;
        }
        if (state != State.LOBBY) throw new QuizRoomException("ROOM_STARTED");
        int capacity = proctoringEnabled ? MAX_HD_PROCTORED_PLAYERS : MAX_PLAYERS;
        if (playerCount() >= capacity) throw new QuizRoomException("ROOM_FULL");
        PlayerState joined = new PlayerState(client.getPlayerId(), client.getUsername(),
                false, true, client,
                proctoringEnabled ? Payloads.CameraStatus.INITIALIZING
                        : Payloads.CameraStatus.NOT_REQUIRED,
                proctoringEnabled ? Payloads.CalibrationStatus.PENDING
                        : Payloads.CalibrationStatus.NOT_REQUIRED);
        members.put(joined.userId, joined);
        client.setCurrentQuizRoom(this);
        LOGGER.info(() -> "quiz_player_joined pin=" + maskPin(pin)
                + " userId=" + joined.userId + " proctoring=" + proctoringEnabled);
        sendLobbyToAll();
    }

    synchronized void start(ClientHandler requester) {
        requireHost(requester);
        if (state != State.LOBBY) throw new QuizRoomException("ROOM_STARTED");
        if (connectedPlayerCount() < MIN_PLAYERS) {
            LOGGER.warning(() -> "quiz_start_rejected pin=" + maskPin(pin)
                    + " reason=NOT_ENOUGH_PLAYERS connectedPlayers=" + connectedPlayerCount());
            throw new QuizRoomException("NOT_ENOUGH_PLAYERS");
        }
        LOGGER.info(() -> "quiz_start_accepted pin=" + maskPin(pin)
                + " connectedPlayers=" + connectedPlayerCount()
                + " cameraStates=" + cameraStateSummary());
        state = State.RUNNING;
        startedAtNanos = nanoTime.getAsLong();
        startedAtEpochMillis = System.currentTimeMillis();
        roomDeadlineNanos = startedAtNanos + TimeUnit.SECONDS.toNanos(durationSeconds);
        roomTimeout = scheduler.schedule(() -> finishNormally(),
                durationSeconds, TimeUnit.SECONDS);

        for (PlayerState member : members.values()) {
            if (member.client != null) {
                member.client.send(new Message(MessageType.QUIZ_ROOM_START,
                        Payloads.toJson(new Payloads.QuizRoomStarted(
                                pin, title, durationSeconds, member.playing, member.host,
                                proctoringEnabled))));
            }
        }
        broadcastLeaderboard(false, MessageType.QUIZ_LEADERBOARD);
        for (PlayerState member : members.values()) {
            if (member.playing && !member.left) sendNextQuestion(member);
        }
    }

    synchronized void answer(ClientHandler client, Payloads.QuizAnswerData answer) {
        if (state != State.RUNNING || answer == null) return;
        PlayerState player = members.get(client.getPlayerId());
        if (player == null || player.left || player.forfeited || !player.playing
                || player.client != client
                || !player.awaitingAnswer) return;
        Question question = currentQuestion(player);
        if (!pin.equals(answer.sessionId()) || answer.attempt() != player.attempt
                || answer.questionId() != question.getId()) return;
        long now = nanoTime.getAsLong();
        if (now >= roomDeadlineNanos) {
            finishNormally();
            return;
        }
        if (now >= player.questionDeadlineNanos) {
            onQuestionTimeout(player.userId, player.attempt);
            return;
        }
        int choiceIndex = question.indexOfChoice(answer.choiceId());
        if (choiceIndex < 0) return;
        cancelQuestionTimer(player);
        boolean correct = resolveAnswer(player, question.getChoices().get(choiceIndex), now);
        broadcastLeaderboard(false, MessageType.QUIZ_LEADERBOARD);
        advanceAfterAnswer(player, correct);
    }

    synchronized void leave(ClientHandler client) {
        PlayerState player = members.get(client.getPlayerId());
        if (player == null || player.left) return;
        if (player.host) {
            cancel("HOST_CANCELLED");
            return;
        }
        player.left = true;
        player.awaitingAnswer = false;
        cancelQuestionTimer(player);
        cancelAnswerAdvance(player);
        player.client = null;
        client.clearCurrentQuizRoom(this);
        if (proctoringEnabled && player.playing) {
            updateCameraStatus(player, Payloads.CameraStatus.STOPPED,
                    player.calibrationStatus, false);
        }
        if (state == State.LOBBY) members.remove(player.userId);
        sendLobbyToAll();
        if (state == State.RUNNING) broadcastLeaderboard(false, MessageType.QUIZ_LEADERBOARD);
    }

    synchronized void forfeit(ClientHandler client) {
        if (state == State.FINISHED) return;
        if (state != State.RUNNING) throw new QuizRoomException("ROOM_NOT_RUNNING");
        PlayerState player = members.get(client.getPlayerId());
        if (player == null || player.left || !player.playing || player.client != client
                || !client.isConnected()) {
            throw new QuizRoomException("NOT_IN_ROOM");
        }
        if (player.forfeited) return;
        player.forfeited = true;
        player.awaitingAnswer = false;
        cancelQuestionTimer(player);
        cancelAnswerAdvance(player);
        LOGGER.info(() -> "quiz_player_forfeited pin=" + maskPin(pin)
                + " userId=" + player.userId + " activePlayers=" + activePlayerCount());
        if (proctoringEnabled) {
            updateCameraStatus(player, Payloads.CameraStatus.STOPPED,
                    player.calibrationStatus, false);
        }
        if (activePlayerCount() <= 1) {
            finishNormally("FORFEIT");
        } else {
            broadcastForfeit(player.userId);
            broadcastLeaderboard(false, MessageType.QUIZ_LEADERBOARD);
        }
    }

    synchronized void cancelByHost(ClientHandler client) {
        requireHost(client);
        cancel("HOST_CANCELLED");
    }

    synchronized void shutdown() {
        cancel("SERVER_STOPPED");
    }

    synchronized void disconnected(ClientHandler client) {
        PlayerState player = members.get(client.getPlayerId());
        if (player == null || player.client != client) return;
        player.client = null;
        client.clearCurrentQuizRoom(this);
        if (proctoringEnabled && player.playing && !player.left && !player.forfeited) {
            updateCameraStatus(player, Payloads.CameraStatus.LOST,
                    player.calibrationStatus, true);
        }
        if (player.host && state == State.LOBBY) {
            scheduleHostReconnectTimeout();
            LOGGER.warning(() -> "quiz_host_disconnected pin=" + maskPin(pin)
                    + " reconnectGraceMillis=" + hostReconnectGrace.toMillis());
        }
        if (state == State.LOBBY) sendLobbyToAll();
        if (state == State.RUNNING) broadcastLeaderboard(false, MessageType.QUIZ_LEADERBOARD);
    }

    synchronized boolean reconnect(ClientHandler client) {
        PlayerState player = members.get(client.getPlayerId());
        if (state == State.FINISHED || player == null || player.left) return false;
        player.client = client;
        client.setCurrentQuizRoom(this);
        if (player.host && hostReconnectTimeout != null) {
            hostReconnectTimeout.cancel(false);
            hostReconnectTimeout = null;
        }
        if (proctoringEnabled && player.playing && !player.forfeited) {
            updateCameraStatus(player, Payloads.CameraStatus.INITIALIZING,
                    Payloads.CalibrationStatus.PENDING, false);
        }
        boolean running = state == State.RUNNING;
        client.send(new Message(MessageType.QUIZ_REJOINED,
                Payloads.toJson(new Payloads.QuizRejoinData(
                        lobbyData(player.userId), running, player.playing,
                        proctoringEnabled,
                        running ? roomRemainingSeconds() : 0))));
        if (!running) {
            sendLobbyToAll();
            return true;
        }
        client.send(new Message(MessageType.QUIZ_LEADERBOARD,
                Payloads.toJson(leaderboard(false))));
        if (player.forfeited) {
            client.send(new Message(MessageType.QUIZ_ROOM_FORFEIT_UPDATE,
                    Payloads.toJson(new Payloads.QuizForfeitData(pin, player.userId))));
        }
        if (player.playing && !player.forfeited) {
            long now = nanoTime.getAsLong();
            if (now >= roomDeadlineNanos) finishNormally();
            else if (player.awaitingAnswer && now >= player.questionDeadlineNanos) {
                onQuestionTimeout(player.userId, player.attempt);
            } else if (player.awaitingAnswer) {
                sendCurrentQuestion(player, now);
            } else if (player.answerAdvance == null || player.answerAdvance.isDone()) {
                sendNextQuestion(player);
            }
        }
        return true;
    }

    synchronized void reportProctorStatus(ClientHandler client,
                                           Payloads.ProctorStatusReport report) {
        if (report == null) throw new QuizRoomException("BAD_PROCTOR_STATUS");
        PlayerState player = requireProctoredPlayer(client, report == null ? null : report.pin());
        if (report.cameraStatus() == null || report.calibrationStatus() == null
                || report.cameraStatus() == Payloads.CameraStatus.NOT_APPLICABLE
                || report.cameraStatus() == Payloads.CameraStatus.NOT_REQUIRED) {
            throw new QuizRoomException("BAD_PROCTOR_STATUS");
        }
        LOGGER.info(() -> "proctor_status_received pin=" + maskPin(pin)
                + " userId=" + player.userId + " camera=" + report.cameraStatus()
                + " calibration=" + report.calibrationStatus());
        updateCameraStatus(player, report.cameraStatus(), report.calibrationStatus(), true);
        if (state == State.LOBBY) sendLobbyToHost();
    }

    synchronized void reportProctorEvent(ClientHandler client,
                                          Payloads.ProctorEventReport report) {
        if (report == null) throw new QuizRoomException("BAD_PROCTOR_EVENT");
        PlayerState player = requireProctoredPlayer(client, report == null ? null : report.pin());
        if (state != State.RUNNING) throw new QuizRoomException("ROOM_NOT_RUNNING");
        if (report.type() == null || report.severity() == null
                || report.eventId() == null || report.eventId().length() > 64
                || report.durationMillis() < 0 || report.durationMillis() > 300_000
                || !Double.isFinite(report.confidence())
                || report.confidence() < 0 || report.confidence() > 1) {
            throw new QuizRoomException("BAD_PROCTOR_EVENT");
        }
        try {
            UUID.fromString(report.eventId());
        } catch (IllegalArgumentException error) {
            throw new QuizRoomException("BAD_PROCTOR_EVENT");
        }
        if (!player.recentEventIds.add(report.eventId())) return;
        while (player.recentEventIds.size() > 256) {
            var iterator = player.recentEventIds.iterator();
            iterator.next();
            iterator.remove();
        }
        player.warningCount++;
        ClientHandler host = hostClient();
        if (host != null && host.isConnected()) {
            long now = System.currentTimeMillis();
            host.send(new Message(MessageType.PROCTOR_EVENT,
                    Payloads.toJson(new Payloads.ProctorEventData(
                            pin, report.eventId(), player.userId, player.username,
                            report.type(), report.severity(), report.frameSequence(),
                            report.occurredAtEpochMillis(), now, report.durationMillis(),
                            report.confidence(), player.warningCount))));
        }
    }

    private PlayerState requireProctoredPlayer(ClientHandler client, String reportPin) {
        if (!proctoringEnabled) throw new QuizRoomException("PROCTORING_NOT_ENABLED");
        if (!pin.equals(reportPin)) throw new QuizRoomException("NOT_IN_ROOM");
        PlayerState player = members.get(client.getPlayerId());
        if (player == null || player.left || player.forfeited || !player.playing || player.host
                || player.client != client) {
            throw new QuizRoomException("NOT_PROCTORED_PLAYER");
        }
        return player;
    }

    private void updateCameraStatus(PlayerState player, Payloads.CameraStatus cameraStatus,
                                    Payloads.CalibrationStatus calibrationStatus,
                                    boolean countWarning) {
        boolean changed = player.cameraStatus != cameraStatus;
        player.cameraStatus = cameraStatus;
        player.calibrationStatus = calibrationStatus;
        if (changed && countWarning && abnormal(cameraStatus)) player.warningCount++;
        ClientHandler host = hostClient();
        if (host != null && host.isConnected() && player.userId != hostId) {
            host.send(new Message(MessageType.PROCTOR_STATUS_UPDATE,
                    Payloads.toJson(new Payloads.ProctorStatusUpdate(
                            pin, player.userId, player.username, player.cameraStatus,
                            player.calibrationStatus,
                            player.client != null && player.client.isConnected(),
                            player.warningCount, System.currentTimeMillis()))));
        }
    }

    private static boolean abnormal(Payloads.CameraStatus status) {
        return status == Payloads.CameraStatus.DENIED
                || status == Payloads.CameraStatus.NOT_FOUND
                || status == Payloads.CameraStatus.FAILED
                || status == Payloads.CameraStatus.LOST
                || status == Payloads.CameraStatus.BLOCKED;
    }

    private ClientHandler hostClient() {
        PlayerState host = members.get(hostId);
        return host == null ? null : host.client;
    }

    private void sendNextQuestion(PlayerState player) {
        if (state != State.RUNNING || player.left || player.forfeited) return;
        long now = nanoTime.getAsLong();
        long roomRemaining = roomDeadlineNanos - now;
        if (roomRemaining <= 0) {
            finishNormally();
            return;
        }
        player.attempt++;
        player.awaitingAnswer = true;
        player.questionStartedNanos = now;
        player.questionsPresented++;
        questionAggregates.get(currentQuestion(player).getId()).presentations++;
        player.questionDeadlineNanos = now + Math.min(
                TimeUnit.SECONDS.toNanos(QUESTION_SECONDS), roomRemaining);
        int expectedAttempt = player.attempt;
        long delay = player.questionDeadlineNanos - now;
        player.questionTimeout = scheduler.schedule(
                () -> onQuestionTimeout(player.userId, expectedAttempt), delay, TimeUnit.NANOSECONDS);
        sendCurrentQuestion(player, now);
    }

    private void sendCurrentQuestion(PlayerState player, long now) {
        if (player.client == null || !player.client.isConnected()) return;
        Question question = currentQuestion(player);
        int questionSeconds = ceilSeconds(player.questionDeadlineNanos - now);
        player.client.send(new Message(MessageType.QUIZ_QUESTION,
                Payloads.toJson(new Payloads.QuizQuestionData(
                        pin, pin, player.attempt, question.getId(), question.getContent(),
                        question.getChoices().stream().map(choice -> new Payloads.ChoiceData(
                                choice.id(), choice.content(), choice.position())).toList(),
                        questionSeconds, roomRemainingSeconds()))));
    }

    private synchronized void onQuestionTimeout(long userId, int expectedAttempt) {
        if (state != State.RUNNING) return;
        PlayerState player = members.get(userId);
        if (player == null || player.left || player.forfeited || !player.awaitingAnswer
                || player.attempt != expectedAttempt) return;
        if (nanoTime.getAsLong() >= roomDeadlineNanos) {
            finishNormally();
            return;
        }
        resolveAnswer(player, null, nanoTime.getAsLong());
        broadcastLeaderboard(false, MessageType.QUIZ_LEADERBOARD);
        advance(player);
    }

    private boolean resolveAnswer(PlayerState player, Choice chosen, long now) {
        Question question = currentQuestion(player);
        player.awaitingAnswer = false;
        boolean correct = chosen != null && chosen.correct();
        QuestionAggregate aggregate = questionAggregates.get(question.getId());
        if (chosen == null) {
            player.timedOut++;
            aggregate.timedOut++;
        } else {
            long responseMillis = TimeUnit.NANOSECONDS.toMillis(
                    Math.max(0, now - player.questionStartedNanos));
            player.answersSubmitted++;
            player.totalResponseMillis += responseMillis;
            aggregate.answersSubmitted++;
            aggregate.responseMillis += responseMillis;
            aggregate.responseCount++;
            aggregate.choiceSelections.merge(chosen.id(), 1, Integer::sum);
            if (correct) aggregate.correctAnswers++;
            else aggregate.incorrectAnswers++;
        }
        int earned = 0;
        if (correct) {
            long remaining = Math.max(0, player.questionDeadlineNanos - now);
            earned = 500 + (int) Math.floor(500.0 * remaining
                    / TimeUnit.SECONDS.toNanos(QUESTION_SECONDS));
            earned = Math.max(500, Math.min(1000, earned));
            player.score += earned;
            player.correctAnswers++;
        }
        long correctId = question.getChoices().get(question.getCorrectAnswerIndex()).id();
        if (player.client != null && player.client.isConnected()) {
            player.client.send(new Message(MessageType.QUIZ_ANSWER_RESULT,
                    Payloads.toJson(new Payloads.QuizAnswerResult(
                            pin, player.attempt, question.getId(), correct,
                            chosen == null ? null : chosen.id(), correctId, earned, player.score))));
        }
        return correct;
    }

    private void advanceAfterAnswer(PlayerState player, boolean correct) {
        if (correct) {
            advance(player);
            return;
        }
        player.answerAdvance = scheduler.schedule(() -> {
            synchronized (QuizRoom.this) {
                player.answerAdvance = null;
                if (state == State.RUNNING && !player.left && !player.forfeited) {
                    advance(player);
                }
            }
        }, INCORRECT_ANSWER_FEEDBACK_SECONDS, TimeUnit.SECONDS);
    }

    private void advance(PlayerState player) {
        player.position = (player.position + 1) % questions.size();
        sendNextQuestion(player);
    }

    private synchronized void finishNormally() {
        finishNormally("TIME_LIMIT");
    }

    private synchronized void finishNormally(String endReason) {
        if (state == State.FINISHED) return;
        if ("TIME_LIMIT".equals(endReason)) {
            for (PlayerState member : members.values()) {
                if (member.awaitingAnswer && !member.left && !member.forfeited) {
                    resolveAnswer(member, null, roomDeadlineNanos);
                }
            }
        }
        state = State.FINISHED;
        cancelTimers();
        Payloads.QuizLeaderboardData leaderboard = leaderboard(true);
        Payloads.QuizRoomResultData result = new Payloads.QuizRoomResultData(
                pin, endReason, leaderboard.entries(), forfeitedUserIds());
        for (PlayerState member : members.values()) {
            if (member.client != null && member.client.isConnected()) {
                member.client.send(new Message(MessageType.QUIZ_ROOM_RESULT,
                        Payloads.toJson(result)));
                member.client.send(new Message(MessageType.QUIZ_ROOM_FINISHED,
                        Payloads.toJson(leaderboard)));
            }
        }
        reportCallback.accept(createReport(endReason));
        clearClients();
        finishedCallback.accept(this);
    }

    private Payloads.QuizRoomHostReport createReport(String endReason) {
        long finishedAt = System.currentTimeMillis();
        long elapsedNanos = Math.max(0, nanoTime.getAsLong() - startedAtNanos);
        Map<Long, Integer> ranks = new LinkedHashMap<>();
        for (Payloads.QuizLeaderboardEntry entry : leaderboard(true).entries()) {
            ranks.put(entry.userId(), entry.rank());
        }
        List<Payloads.QuizRoomPlayerStats> playerStats = members.values().stream()
                .filter(member -> member.playing)
                .sorted(Comparator.comparingInt(
                        (PlayerState member) -> ranks.getOrDefault(member.userId,
                                Integer.MAX_VALUE))
                        .thenComparing(member -> member.username, String.CASE_INSENSITIVE_ORDER))
                .map(member -> new Payloads.QuizRoomPlayerStats(
                        member.userId, member.username, ranks.getOrDefault(member.userId, 0),
                        member.score, member.questionsPresented, member.answersSubmitted,
                        member.correctAnswers, member.timedOut,
                        percentage(member.correctAnswers, member.answersSubmitted),
                        member.answersSubmitted == 0 ? 0
                                : member.totalResponseMillis / member.answersSubmitted,
                        member.forfeited,
                        member.client != null && member.client.isConnected()))
                .toList();
        List<Payloads.QuizRoomQuestionStats> questionStats = questionAggregates.values().stream()
                .map(aggregate -> new Payloads.QuizRoomQuestionStats(
                        aggregate.question.getId(), aggregate.position,
                        aggregate.question.getContent(), aggregate.presentations,
                        aggregate.answersSubmitted, aggregate.correctAnswers,
                        aggregate.incorrectAnswers, aggregate.timedOut,
                        percentage(aggregate.correctAnswers, aggregate.answersSubmitted),
                        aggregate.responseCount == 0 ? 0
                                : aggregate.responseMillis / aggregate.responseCount,
                        aggregate.question.getChoices().stream()
                                .map(choice -> new Payloads.QuizRoomChoiceStats(
                                        choice.id(), choice.position(), choice.content(),
                                        choice.correct(), aggregate.choiceSelections
                                                .getOrDefault(choice.id(), 0)))
                                .toList()))
                .toList();
        return new Payloads.QuizRoomHostReport(UUID.randomUUID().toString(), pin, title,
                startedAtEpochMillis, finishedAt,
                durationSeconds, (int) Math.min(durationSeconds,
                        TimeUnit.NANOSECONDS.toSeconds(elapsedNanos)),
                endReason, playerStats, questionStats);
    }

    private static double percentage(int numerator, int denominator) {
        if (denominator <= 0) return 0;
        return Math.round(numerator * 10_000.0 / denominator) / 100.0;
    }

    private void cancel(String reason) {
        if (state == State.FINISHED) return;
        state = State.FINISHED;
        cancelTimers();
        for (PlayerState member : members.values()) {
            if (member.client != null && member.client.isConnected()) {
                member.client.send(new Message(MessageType.QUIZ_ROOM_CANCEL, reason));
            }
        }
        clearClients();
        finishedCallback.accept(this);
    }

    private void cancelTimers() {
        if (roomTimeout != null) roomTimeout.cancel(false);
        if (hostReconnectTimeout != null) hostReconnectTimeout.cancel(false);
        members.values().forEach(player -> {
            cancelQuestionTimer(player);
            cancelAnswerAdvance(player);
        });
    }

    private void scheduleHostReconnectTimeout() {
        if (hostReconnectTimeout != null) hostReconnectTimeout.cancel(false);
        hostReconnectTimeout = scheduler.schedule(this::expireHostDisconnectedLobby,
                hostReconnectGrace.toNanos(), TimeUnit.NANOSECONDS);
    }

    private synchronized void expireHostDisconnectedLobby() {
        if (state != State.LOBBY) return;
        PlayerState host = members.get(hostId);
        if (host == null || host.client == null || !host.client.isConnected()) {
            LOGGER.warning(() -> "quiz_room_expired_host_offline pin=" + maskPin(pin));
            cancel("HOST_DISCONNECTED");
        }
    }

    private void cancelQuestionTimer(PlayerState player) {
        if (player.questionTimeout != null) player.questionTimeout.cancel(false);
        player.questionTimeout = null;
    }

    private void cancelAnswerAdvance(PlayerState player) {
        if (player.answerAdvance != null) player.answerAdvance.cancel(false);
        player.answerAdvance = null;
    }

    private void clearClients() {
        for (PlayerState member : members.values()) {
            if (member.client != null) member.client.clearCurrentQuizRoom(this);
        }
    }

    private void sendLobbyToAll() {
        for (PlayerState member : members.values()) {
            if (!member.left && member.client != null && member.client.isConnected()) {
                member.client.send(new Message(MessageType.QUIZ_LOBBY_UPDATE,
                        Payloads.toJson(lobbyData(member.userId))));
            }
        }
    }

    private void sendLobbyToHost() {
        ClientHandler host = hostClient();
        if (host != null && host.isConnected()) {
            host.send(new Message(MessageType.QUIZ_LOBBY_UPDATE,
                    Payloads.toJson(lobbyData(hostId))));
        }
    }

    private Payloads.QuizLobbyData lobbyData(long viewerId) {
        List<Payloads.QuizLobbyPlayer> data = members.values().stream()
                .filter(member -> !member.left)
                .map(member -> {
                    boolean mayViewProctorState = viewerId == hostId || viewerId == member.userId;
                    return new Payloads.QuizLobbyPlayer(
                        member.userId, member.username, member.host, member.playing,
                        member.client != null && member.client.isConnected(),
                        mayViewProctorState ? member.cameraStatus
                                : Payloads.CameraStatus.NOT_APPLICABLE,
                        mayViewProctorState ? member.calibrationStatus
                                : Payloads.CalibrationStatus.NOT_REQUIRED,
                        mayViewProctorState ? member.warningCount : 0);
                })
                .toList();
        return new Payloads.QuizLobbyData(pin, title, hostUsername(), viewerId == hostId,
                hostPlays, proctoringEnabled, state != State.LOBBY, playerCount(), data);
    }

    private Payloads.QuizLeaderboardData leaderboard(boolean finished) {
        List<PlayerState> ordered = members.values().stream()
                .filter(member -> member.playing)
                .sorted(Comparator.comparing((PlayerState member) -> member.forfeited)
                        .thenComparing(Comparator.comparingInt(
                                (PlayerState member) -> member.score).reversed())
                        .thenComparing(Comparator.comparingInt(
                                (PlayerState member) -> member.correctAnswers).reversed())
                        .thenComparing(member -> member.username, String.CASE_INSENSITIVE_ORDER))
                .toList();
        List<Payloads.QuizLeaderboardEntry> entries = new ArrayList<>();
        int rank = 0;
        int previousScore = -1;
        int previousCorrect = -1;
        for (int index = 0; index < ordered.size(); index++) {
            PlayerState player = ordered.get(index);
            if (index == 0 || player.forfeited != ordered.get(index - 1).forfeited
                    || player.score != previousScore
                    || player.correctAnswers != previousCorrect) rank = index + 1;
            entries.add(new Payloads.QuizLeaderboardEntry(rank, player.userId, player.username,
                    player.score, player.correctAnswers,
                    player.client != null && player.client.isConnected()));
            previousScore = player.score;
            previousCorrect = player.correctAnswers;
        }
        return new Payloads.QuizLeaderboardData(pin, finished, List.copyOf(entries));
    }

    private void broadcastForfeit(long userId) {
        Message message = new Message(MessageType.QUIZ_ROOM_FORFEIT_UPDATE,
                Payloads.toJson(new Payloads.QuizForfeitData(pin, userId)));
        for (PlayerState member : members.values()) {
            if (member.client != null && member.client.isConnected()) member.client.send(message);
        }
    }

    private void broadcastLeaderboard(boolean finished, MessageType type) {
        Payloads.QuizLeaderboardData payload = leaderboard(finished);
        for (PlayerState member : members.values()) {
            if (member.client != null && member.client.isConnected()) {
                member.client.send(new Message(type, Payloads.toJson(payload)));
            }
        }
    }

    private Question currentQuestion(PlayerState player) {
        return questions.get(player.position);
    }

    private int playerCount() {
        return (int) members.values().stream()
                .filter(member -> member.playing && !member.left).count();
    }

    private int connectedPlayerCount() {
        return (int) members.values().stream()
                .filter(member -> member.playing && !member.left
                        && member.client != null && member.client.isConnected()).count();
    }

    private String cameraStateSummary() {
        if (!proctoringEnabled) return "not-required";
        return members.values().stream()
                .filter(member -> member.playing && !member.left)
                .map(member -> member.userId + ":" + member.cameraStatus)
                .toList().toString();
    }

    private int roomRemainingSeconds() {
        if (state != State.RUNNING) return durationSeconds;
        return ceilSeconds(roomDeadlineNanos - nanoTime.getAsLong());
    }

    private String hostUsername() {
        return members.get(hostId).username;
    }

    private void requireHost(ClientHandler client) {
        if (client.getPlayerId() != hostId) throw new QuizRoomException("NOT_HOST");
    }

    private static int ceilSeconds(long nanos) {
        return (int) Math.max(0, (nanos + TimeUnit.SECONDS.toNanos(1) - 1)
                / TimeUnit.SECONDS.toNanos(1));
    }

    public String getPin() { return pin; }
    public synchronized ClientHandler connectedMember(long userId) {
        PlayerState member = members.get(userId);
        return member == null || member.left ? null : member.client;
    }
    synchronized Payloads.QuizLobbyData lobbyFor(long viewerId) { return lobbyData(viewerId); }
    public synchronized boolean isRunning() { return state == State.RUNNING; }
    public synchronized boolean isLobby() { return state == State.LOBBY; }
    public boolean isHost(long userId) { return hostId == userId; }
    public long getHostId() { return hostId; }
    public boolean isProctoringEnabled() { return proctoringEnabled; }
    public synchronized boolean isFinished() { return state == State.FINISHED; }
    public synchronized List<Long> memberIds() { return List.copyOf(members.keySet()); }

    private static final class PlayerState {
        final long userId;
        final String username;
        final boolean host;
        final boolean playing;
        ClientHandler client;
        int position;
        int attempt;
        int score;
        int correctAnswers;
        int questionsPresented;
        int answersSubmitted;
        int timedOut;
        long totalResponseMillis;
        boolean awaitingAnswer;
        boolean forfeited;
        boolean left;
        long questionDeadlineNanos;
        long questionStartedNanos;
        ScheduledFuture<?> questionTimeout;
        ScheduledFuture<?> answerAdvance;
        Payloads.CameraStatus cameraStatus;
        Payloads.CalibrationStatus calibrationStatus;
        int warningCount;
        final Set<String> recentEventIds = new LinkedHashSet<>();

        PlayerState(long userId, String username, boolean host,
                    boolean playing, ClientHandler client,
                    Payloads.CameraStatus cameraStatus,
                    Payloads.CalibrationStatus calibrationStatus) {
            this.userId = userId;
            this.username = username;
            this.host = host;
            this.playing = playing;
            this.client = client;
            this.cameraStatus = cameraStatus;
            this.calibrationStatus = calibrationStatus;
        }
    }

    private static final class QuestionAggregate {
        final Question question;
        final int position;
        final Map<Long, Integer> choiceSelections = new LinkedHashMap<>();
        int presentations;
        int answersSubmitted;
        int correctAnswers;
        int incorrectAnswers;
        int timedOut;
        long responseMillis;
        int responseCount;

        QuestionAggregate(Question question, int position) {
            this.question = question;
            this.position = position;
        }
    }
}
