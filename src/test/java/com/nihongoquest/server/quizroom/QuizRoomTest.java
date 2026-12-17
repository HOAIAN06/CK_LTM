package com.nihongoquest.server.quizroom;

import com.nihongoquest.common.protocol.Message;
import com.nihongoquest.common.protocol.MessageType;
import com.nihongoquest.common.protocol.Payloads;
import com.nihongoquest.server.network.ClientHandler;
import com.nihongoquest.server.question.Question;
import com.nihongoquest.server.question.QuestionFixtures;
import org.junit.jupiter.api.Test;

import java.net.Socket;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.nihongoquest.server.question.QuestionFixtures.question;
import static org.junit.jupiter.api.Assertions.*;

class QuizRoomTest {
    private static final List<Question> BANK = List.of(
            question(1, 4, 1), question(2, 4, 1), question(3, 4, 1));

    @Test
    void lobbyNeedsTwoPlayersAndLocksAfterStart() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        StubClient host = new StubClient(1);
        StubClient guest = new StubClient(2);
        QuizRoom room = room(host, true, scheduler, new AtomicLong(), new AtomicInteger());
        try {
            assertEquals("NOT_ENOUGH_PLAYERS", assertThrows(QuizRoomException.class,
                    () -> room.start(host)).getCode());
            room.join(guest);
            room.start(host);
            assertTrue(room.isRunning());
            assertEquals("ROOM_STARTED", assertThrows(QuizRoomException.class,
                    () -> room.join(new StubClient(3))).getCode());
            assertNotNull(host.first(MessageType.QUIZ_QUESTION));
            assertNotNull(guest.first(MessageType.QUIZ_QUESTION));
        } finally {
            room.cancelByHost(host);
            scheduler.shutdownNow();
        }
    }

    @Test
    void roomAllowsAtMostTwentyPlayersAndHostCancelNotifiesEveryone() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        StubClient host = new StubClient(1);
        StubClient lastGuest = null;
        QuizRoom room = room(host, true, scheduler, new AtomicLong(), new AtomicInteger());
        try {
            for (int id = 2; id <= 20; id++) {
                lastGuest = new StubClient(id);
                room.join(lastGuest);
            }
            StubClient overflow = new StubClient(21);
            assertEquals("ROOM_FULL", assertThrows(QuizRoomException.class,
                    () -> room.join(overflow)).getCode());
            room.cancelByHost(host);
            assertTrue(room.isFinished());
            assertEquals("HOST_CANCELLED",
                    lastGuest.last(MessageType.QUIZ_ROOM_CANCEL).payloadText());
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test
    void hostMayControlWithoutAppearingInPlayerLeaderboard() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        StubClient host = new StubClient(1);
        StubClient first = new StubClient(2);
        StubClient second = new StubClient(3);
        QuizRoom room = room(host, false, scheduler, new AtomicLong(), new AtomicInteger());
        try {
            room.join(first);
            room.join(second);
            room.start(host);

            assertNull(host.firstOrNull(MessageType.QUIZ_QUESTION));
            Payloads.QuizLeaderboardData board = Payloads.fromJson(
                    host.last(MessageType.QUIZ_LEADERBOARD).getPayload(),
                    Payloads.QuizLeaderboardData.class);
            assertEquals(2, board.entries().size());
            assertTrue(board.entries().stream().noneMatch(entry -> entry.userId() == 1));
            assertEquals(1, board.entries().get(0).rank());
            assertEquals(1, board.entries().get(1).rank());
        } finally {
            room.cancelByHost(host);
            scheduler.shutdownNow();
        }
    }

    @Test
    void scoresBySpeedAndBuildsLiveLeaderboardWithTiedRanks() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        AtomicLong time = new AtomicLong();
        StubClient host = new StubClient(1);
        StubClient guest = new StubClient(2);
        QuizRoom room = room(host, true, scheduler, time, new AtomicInteger());
        try {
            room.join(guest);
            room.start(host);
            Payloads.QuizQuestionData hostQuestion = questionData(host);
            Payloads.QuizQuestionData guestQuestion = questionData(guest);

            room.answer(host, answer(hostQuestion, 0));
            Payloads.QuizAnswerResult fast = Payloads.fromJson(
                    host.last(MessageType.QUIZ_ANSWER_RESULT).getPayload(),
                    Payloads.QuizAnswerResult.class);
            assertEquals(1000, fast.scoreAwarded());

            time.set(TimeUnit.SECONDS.toNanos(15));
            room.answer(guest, answer(guestQuestion, 0));
            Payloads.QuizAnswerResult slower = Payloads.fromJson(
                    guest.last(MessageType.QUIZ_ANSWER_RESULT).getPayload(),
                    Payloads.QuizAnswerResult.class);
            assertEquals(750, slower.scoreAwarded());

            Payloads.QuizLeaderboardData board = Payloads.fromJson(
                    host.last(MessageType.QUIZ_LEADERBOARD).getPayload(),
                    Payloads.QuizLeaderboardData.class);
            assertEquals(1, board.entries().getFirst().rank());
            assertEquals("player1", board.entries().getFirst().username());
            assertEquals(1000, board.entries().getFirst().score());
        } finally {
            room.cancelByHost(host);
            scheduler.shutdownNow();
        }
    }

    @Test
    void incorrectAnswerWaitsForFeedbackWhileCorrectAnswerAdvancesImmediately() throws Exception {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        StubClient host = new StubClient(1);
        StubClient guest = new StubClient(2);
        QuizRoom room = room(host, true, scheduler, new AtomicLong(), new AtomicInteger());
        try {
            room.join(guest);
            room.start(host);
            Payloads.QuizQuestionData first = questionData(host);
            room.answer(host, answer(first, 0));
            assertEquals(2, host.count(MessageType.QUIZ_QUESTION),
                    "a correct answer must advance immediately");

            Payloads.QuizQuestionData second = questionData(host);
            room.answer(host, answer(second, 1));
            assertEquals(2, host.count(MessageType.QUIZ_QUESTION),
                    "an incorrect answer must leave time to read the feedback");
            Thread.sleep(1_800);
            assertEquals(2, host.count(MessageType.QUIZ_QUESTION));
            Thread.sleep(400);
            assertEquals(3, host.count(MessageType.QUIZ_QUESTION));
            assertEquals(3, questionData(host).attempt());
        } finally {
            room.cancelByHost(host);
            scheduler.shutdownNow();
        }
    }

    @Test
    void disconnectRejoinsSameAttemptButExplicitLeaveCannotRejoin() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        AtomicLong time = new AtomicLong();
        StubClient host = new StubClient(1);
        StubClient guest = new StubClient(2);
        QuizRoom room = room(host, true, scheduler, time, new AtomicInteger());
        try {
            room.join(guest);
            room.start(host);
            Payloads.QuizQuestionData original = questionData(guest);
            guest.connected = false;
            room.disconnected(guest);
            assertTrue(room.isRunning());

            time.set(TimeUnit.SECONDS.toNanos(10));
            StubClient reconnected = new StubClient(2);
            assertTrue(room.reconnect(reconnected));
            Payloads.QuizQuestionData resumed = Payloads.fromJson(
                    reconnected.last(MessageType.QUIZ_QUESTION).getPayload(),
                    Payloads.QuizQuestionData.class);
            assertEquals(original.attempt(), resumed.attempt());
            assertEquals(original.questionId(), resumed.questionId());
            assertEquals(20, resumed.questionDurationSeconds());
            assertNotNull(reconnected.first(MessageType.QUIZ_REJOINED));

            room.leave(reconnected);
            assertFalse(room.reconnect(new StubClient(2)));
        } finally {
            room.cancelByHost(host);
            scheduler.shutdownNow();
        }
    }

    @Test
    void disconnectedLobbyHostGetsReconnectGraceThenRoomIsCancelled() throws Exception {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        StubClient host = new StubClient(1);
        StubClient guest = new StubClient(2);
        CountDownLatch finished = new CountDownLatch(1);
        QuizRoom room = new QuizRoom("123456", host, "Demo", true, false, 180, BANK,
                scheduler, System::nanoTime, Duration.ofMillis(80), ignored -> finished.countDown());
        try {
            room.join(guest);
            host.connected = false;
            room.disconnected(host);

            Payloads.QuizLobbyData lobby = Payloads.fromJson(
                    guest.last(MessageType.QUIZ_LOBBY_UPDATE).getPayload(),
                    Payloads.QuizLobbyData.class);
            assertFalse(lobby.members().getFirst().connected());
            assertTrue(finished.await(2, TimeUnit.SECONDS));
            assertEquals("HOST_DISCONNECTED",
                    guest.last(MessageType.QUIZ_ROOM_CANCEL).payloadText());
            assertTrue(room.isFinished());
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test
    void hostReconnectDuringLobbyGraceKeepsRoomOpen() throws Exception {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        StubClient host = new StubClient(1);
        StubClient guest = new StubClient(2);
        AtomicInteger finished = new AtomicInteger();
        QuizRoom room = new QuizRoom("123456", host, "Demo", true, false, 180, BANK,
                scheduler, System::nanoTime, Duration.ofMillis(150),
                ignored -> finished.incrementAndGet());
        try {
            room.join(guest);
            host.connected = false;
            room.disconnected(host);
            StubClient reconnectedHost = new StubClient(1);
            assertTrue(room.reconnect(reconnectedHost));

            Thread.sleep(250);

            assertFalse(room.isFinished());
            assertEquals(0, finished.get());
            Payloads.QuizRejoinData rejoin = Payloads.fromJson(
                    reconnectedHost.last(MessageType.QUIZ_REJOINED).getPayload(),
                    Payloads.QuizRejoinData.class);
            assertTrue(rejoin.lobby().members().getFirst().connected());
            room.cancelByHost(reconnectedHost);
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test
    void roomRepeatsQuestionsAndFinishesAtSharedDeadline() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        AtomicLong time = new AtomicLong();
        AtomicInteger finished = new AtomicInteger();
        StubClient host = new StubClient(1);
        StubClient guest = new StubClient(2);
        QuizRoom room = room(host, true, scheduler, time, finished);
        try {
            room.join(guest);
            room.start(host);
            for (int attempt = 1; attempt <= 3; attempt++) {
                Payloads.QuizQuestionData current = Payloads.fromJson(
                        host.last(MessageType.QUIZ_QUESTION).getPayload(),
                        Payloads.QuizQuestionData.class);
                assertEquals(attempt, current.attempt());
                room.answer(host, answer(current, 0));
            }

            Payloads.QuizQuestionData repeated = Payloads.fromJson(
                    host.last(MessageType.QUIZ_QUESTION).getPayload(),
                    Payloads.QuizQuestionData.class);
            assertEquals(4, repeated.attempt());
            assertEquals(1, repeated.questionId());

            time.set(TimeUnit.MINUTES.toNanos(3));
            room.answer(host, answer(repeated, 0));
            assertTrue(room.isFinished());
            assertEquals(1, finished.get());
            Payloads.QuizLeaderboardData finalBoard = Payloads.fromJson(
                    host.last(MessageType.QUIZ_ROOM_FINISHED).getPayload(),
                    Payloads.QuizLeaderboardData.class);
            assertTrue(finalBoard.finished());
            Payloads.QuizRoomResultData result = Payloads.fromJson(
                    host.last(MessageType.QUIZ_ROOM_RESULT).getPayload(),
                    Payloads.QuizRoomResultData.class);
            assertEquals("TIME_LIMIT", result.endReason());
            assertTrue(result.forfeitedUserIds().isEmpty());
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test
    void finalReportAggregatesAnswersTimeoutsChoicesAndResponseTimes() throws InterruptedException {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        AtomicLong time = new AtomicLong();
        AtomicReference<Payloads.QuizRoomHostReport> report = new AtomicReference<>();
        StubClient host = new StubClient(1);
        StubClient guest = new StubClient(2);
        QuizRoom room = new QuizRoom("123456", host, "Demo", true, false, 180, BANK,
                scheduler, time::get, QuizRoom.HOST_RECONNECT_GRACE,
                ignored -> { }, report::set);
        try {
            room.join(guest);
            room.start(host);
            Payloads.QuizQuestionData hostQuestion = questionData(host);
            Payloads.QuizQuestionData guestQuestion = questionData(guest);
            room.answer(host, answer(hostQuestion, 0));
            room.answer(guest, answer(guestQuestion, 1));

            time.set(TimeUnit.SECONDS.toNanos(31));
            room.answer(host, answer(questionData(host), 0));
            Thread.sleep(2_100);
            time.set(TimeUnit.MINUTES.toNanos(3));
            room.answer(guest, answer(questionData(guest), 0));

            Payloads.QuizRoomHostReport finalReport = report.get();
            assertNotNull(finalReport);
            assertEquals("TIME_LIMIT", finalReport.endReason());
            Payloads.QuizRoomPlayerStats hostStats = finalReport.players().stream()
                    .filter(player -> player.userId() == 1).findFirst().orElseThrow();
            assertEquals(3, hostStats.questionsPresented());
            assertEquals(1, hostStats.answersSubmitted());
            assertEquals(1, hostStats.correctAnswers());
            assertEquals(2, hostStats.timedOut());
            assertEquals(100.0, hostStats.accuracyPercent());

            Payloads.QuizRoomQuestionStats questionStats = finalReport.questions().getFirst();
            assertEquals(2, questionStats.presentations());
            assertEquals(2, questionStats.answersSubmitted());
            assertEquals(1, questionStats.correctAnswers());
            assertEquals(1, questionStats.incorrectAnswers());
            assertEquals(0, questionStats.timedOut());
            assertEquals(50.0, questionStats.accuracyPercent());
            assertEquals(1, questionStats.choices().stream()
                    .filter(Payloads.QuizRoomChoiceStats::correct)
                    .mapToInt(Payloads.QuizRoomChoiceStats::selectedCount).sum());
            Payloads.QuizRoomQuestionStats timedOutQuestion = finalReport.questions().stream()
                    .filter(question -> question.position() == 2).findFirst().orElseThrow();
            assertEquals(2, timedOutQuestion.timedOut());
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test
    void forfeitsEliminatePlayersAndFinishWhenOnlyOneRemains() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        StubClient host = new StubClient(1);
        StubClient first = new StubClient(2);
        StubClient second = new StubClient(3);
        QuizRoom room = room(host, true, scheduler, new AtomicLong(), new AtomicInteger());
        try {
            room.join(first);
            room.join(second);
            room.start(host);

            room.forfeit(first);
            assertFalse(room.isFinished());
            Payloads.QuizLeaderboardData liveBoard = Payloads.fromJson(
                    host.last(MessageType.QUIZ_LEADERBOARD).getPayload(),
                    Payloads.QuizLeaderboardData.class);
            Payloads.QuizForfeitData forfeit = Payloads.fromJson(
                    host.last(MessageType.QUIZ_ROOM_FORFEIT_UPDATE).getPayload(),
                    Payloads.QuizForfeitData.class);
            assertEquals(2L, forfeit.userId());
            assertFalse(liveBoard.finished());

            room.forfeit(second);
            assertTrue(room.isFinished());
            for (StubClient client : List.of(host, first, second)) {
                Payloads.QuizRoomResultData finalBoard = Payloads.fromJson(
                        client.last(MessageType.QUIZ_ROOM_RESULT).getPayload(),
                        Payloads.QuizRoomResultData.class);
                assertEquals("FORFEIT", finalBoard.endReason());
                assertEquals(List.of(2L, 3L), finalBoard.forfeitedUserIds());
                assertEquals(1, finalBoard.entries().getFirst().rank());
            }
            assertDoesNotThrow(() -> room.forfeit(first));
        } finally {
            room.shutdown();
            scheduler.shutdownNow();
        }
    }

    @Test
    void forfeitingInDuelImmediatelyBroadcastsFinalResults() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        StubClient host = new StubClient(1);
        StubClient guest = new StubClient(2);
        QuizRoom room = room(host, true, scheduler, new AtomicLong(), new AtomicInteger());
        try {
            room.join(guest);
            room.start(host);
            room.forfeit(guest);

            assertTrue(room.isFinished());
            for (StubClient client : List.of(host, guest)) {
                Payloads.QuizRoomResultData result = Payloads.fromJson(
                        client.last(MessageType.QUIZ_ROOM_RESULT).getPayload(),
                        Payloads.QuizRoomResultData.class);
                assertEquals("FORFEIT", result.endReason());
                assertEquals(List.of(2L), result.forfeitedUserIds());
                assertEquals(2, result.entries().size());
            }
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test
    void proctoredHostControlsRoomWithoutReceivingQuestions() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        StubClient host = new StubClient(1);
        StubClient first = new StubClient(2);
        StubClient second = new StubClient(3);
        QuizRoom room = room(host, false, true, scheduler, new AtomicLong(), new AtomicInteger());
        try {
            room.join(first);
            room.join(second);
            room.start(host);

            assertNull(host.firstOrNull(MessageType.QUIZ_QUESTION));
            assertNotNull(first.first(MessageType.QUIZ_QUESTION));
            Payloads.QuizRoomStarted started = Payloads.fromJson(
                    host.last(MessageType.QUIZ_ROOM_START).getPayload(),
                    Payloads.QuizRoomStarted.class);
            assertTrue(started.proctoringEnabled());
            assertFalse(started.playing());
        } finally {
            room.cancelByHost(host);
            scheduler.shutdownNow();
        }
    }

    @Test
    void proctorStatusAndEventsAreForwardedOnlyToHostAndDeduplicated() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        StubClient host = new StubClient(1);
        StubClient first = new StubClient(2);
        StubClient second = new StubClient(3);
        QuizRoom room = room(host, false, true, scheduler, new AtomicLong(), new AtomicInteger());
        try {
            room.join(first);
            room.join(second);
            room.reportProctorStatus(first, new Payloads.ProctorStatusReport(
                    "123456", Payloads.CameraStatus.DENIED,
                    Payloads.CalibrationStatus.FAILED, "user denied", 10));
            room.reportProctorStatus(first, new Payloads.ProctorStatusReport(
                    "123456", Payloads.CameraStatus.DENIED,
                    Payloads.CalibrationStatus.FAILED, "duplicate", 11));

            Payloads.ProctorStatusUpdate status = Payloads.fromJson(
                    host.last(MessageType.PROCTOR_STATUS_UPDATE).getPayload(),
                    Payloads.ProctorStatusUpdate.class);
            assertEquals(1, status.warningCount());
            assertEquals(Payloads.CameraStatus.DENIED, status.cameraStatus());
            assertNull(second.firstOrNull(MessageType.PROCTOR_STATUS_UPDATE));

            room.start(host);
            String eventId = UUID.randomUUID().toString();
            Payloads.ProctorEventReport event = new Payloads.ProctorEventReport(
                    "123456", eventId, Payloads.ProctorEventType.LOOKING_AWAY,
                    Payloads.ProctorSeverity.EVIDENCE, 42, 20, 2_000, 0.9);
            room.reportProctorEvent(first, event);
            room.reportProctorEvent(first, event);

            assertEquals(1, host.count(MessageType.PROCTOR_EVENT));
            Payloads.ProctorEventData data = Payloads.fromJson(
                    host.last(MessageType.PROCTOR_EVENT).getPayload(),
                    Payloads.ProctorEventData.class);
            assertEquals(2, data.warningCount());
            assertEquals(2, data.userId());
            assertNull(second.firstOrNull(MessageType.PROCTOR_EVENT));
        } finally {
            room.cancelByHost(host);
            scheduler.shutdownNow();
        }
    }

    @Test
    void monitoredRoomStartsRegardlessOfCameraState() {
        List<Payloads.CameraStatus> states = List.of(
                Payloads.CameraStatus.READY,
                Payloads.CameraStatus.INITIALIZING,
                Payloads.CameraStatus.DENIED,
                Payloads.CameraStatus.NOT_FOUND,
                Payloads.CameraStatus.FAILED,
                Payloads.CameraStatus.LOST,
                Payloads.CameraStatus.BLOCKED,
                Payloads.CameraStatus.STOPPED);

        for (Payloads.CameraStatus state : states) {
            ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
            StubClient host = new StubClient(1);
            StubClient first = new StubClient(2);
            StubClient second = new StubClient(3);
            QuizRoom room = room(host, false, true, scheduler,
                    new AtomicLong(), new AtomicInteger());
            try {
                room.join(first);
                room.join(second);
                room.reportProctorStatus(first, new Payloads.ProctorStatusReport(
                        "123456", state, Payloads.CalibrationStatus.PENDING,
                        "test", System.currentTimeMillis()));
                room.start(host);
                assertTrue(room.isRunning(), () -> "Camera state blocked start: " + state);
            } finally {
                if (!room.isFinished()) room.cancelByHost(host);
                scheduler.shutdownNow();
            }
        }
    }

    @Test
    void proctorDisconnectAndReconnectPublishCameraTransitions() {
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        StubClient host = new StubClient(1);
        StubClient first = new StubClient(2);
        StubClient second = new StubClient(3);
        QuizRoom room = room(host, false, true, scheduler, new AtomicLong(), new AtomicInteger());
        try {
            room.join(first);
            room.join(second);
            room.start(host);
            first.connected = false;
            room.disconnected(first);
            Payloads.ProctorStatusUpdate lost = Payloads.fromJson(
                    host.last(MessageType.PROCTOR_STATUS_UPDATE).getPayload(),
                    Payloads.ProctorStatusUpdate.class);
            assertEquals(Payloads.CameraStatus.LOST, lost.cameraStatus());
            assertFalse(lost.connected());

            StubClient reconnected = new StubClient(2);
            assertTrue(room.reconnect(reconnected));
            Payloads.ProctorStatusUpdate initializing = Payloads.fromJson(
                    host.last(MessageType.PROCTOR_STATUS_UPDATE).getPayload(),
                    Payloads.ProctorStatusUpdate.class);
            assertEquals(Payloads.CameraStatus.INITIALIZING, initializing.cameraStatus());
            assertTrue(initializing.connected());
            Payloads.QuizRejoinData rejoin = Payloads.fromJson(
                    reconnected.last(MessageType.QUIZ_REJOINED).getPayload(),
                    Payloads.QuizRejoinData.class);
            assertEquals(Payloads.CameraStatus.INITIALIZING,
                    rejoin.lobby().members().stream()
                            .filter(member -> member.userId() == 2).findFirst().orElseThrow()
                            .cameraStatus());
        } finally {
            room.cancelByHost(host);
            scheduler.shutdownNow();
        }
    }

    private static QuizRoom room(StubClient host, boolean hostPlays,
                                 ScheduledExecutorService scheduler, AtomicLong time,
                                 AtomicInteger finished) {
        return room(host, hostPlays, false, scheduler, time, finished);
    }

    private static QuizRoom room(StubClient host, boolean hostPlays,
                                 boolean proctoringEnabled,
                                 ScheduledExecutorService scheduler, AtomicLong time,
                                 AtomicInteger finished) {
        return new QuizRoom("123456", host, "Demo", hostPlays, proctoringEnabled, 180, BANK,
                scheduler, time::get, ignored -> finished.incrementAndGet());
    }

    private static Payloads.QuizQuestionData questionData(StubClient client) {
        return Payloads.fromJson(client.last(MessageType.QUIZ_QUESTION).getPayload(),
                Payloads.QuizQuestionData.class);
    }

    private static Payloads.QuizAnswerData answer(Payloads.QuizQuestionData question, int index) {
        return new Payloads.QuizAnswerData(question.sessionId(), question.attempt(),
                question.questionId(), question.choices().get(index).choiceId());
    }

    private static final class StubClient extends ClientHandler {
        final List<Message> messages = new CopyOnWriteArrayList<>();
        final long id;
        boolean connected = true;

        StubClient(long id) {
            super(new Socket());
            this.id = id;
            setAuthenticatedPlayer(id, "player" + id);
        }

        @Override public boolean isConnected() { return connected; }
        @Override public boolean isAuthenticated() { return true; }
        @Override public void send(Message message) { messages.add(message); }

        Message first(MessageType type) {
            return messages.stream().filter(message -> message.getType() == type)
                    .findFirst().orElseThrow();
        }

        Message firstOrNull(MessageType type) {
            return messages.stream().filter(message -> message.getType() == type)
                    .findFirst().orElse(null);
        }

        Message last(MessageType type) {
            return messages.stream().filter(message -> message.getType() == type)
                    .reduce((first, second) -> second).orElseThrow();
        }

        long count(MessageType type) {
            return messages.stream().filter(message -> message.getType() == type).count();
        }
    }
}
