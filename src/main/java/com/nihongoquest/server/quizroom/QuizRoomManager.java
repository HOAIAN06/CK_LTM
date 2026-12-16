package com.nihongoquest.server.quizroom;

import com.nihongoquest.common.protocol.Message;
import com.nihongoquest.common.protocol.MessageType;
import com.nihongoquest.common.protocol.Payloads;
import com.nihongoquest.server.network.ClientHandler;
import com.nihongoquest.server.question.Choice;
import com.nihongoquest.server.question.Question;
import com.nihongoquest.server.quiz.QuizSetException;
import com.nihongoquest.server.quiz.QuizSetService;

import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntSupplier;
import java.util.logging.Logger;

import static com.nihongoquest.common.logging.RuntimeLog.maskPin;

/** Quản lý PIN và ánh xạ tài khoản vào phòng Quiz đang hoạt động. */
public class QuizRoomManager {
    private static final Logger LOGGER = Logger.getLogger(QuizRoomManager.class.getName());
    private final QuizSetService quizSets;
    private final ScheduledExecutorService scheduler;
    private final QuizRoomReportRepository reports;
    private final IntSupplier pinSupplier;
    private final Duration hostReconnectGrace;
    private final Map<String, QuizRoom> rooms = new ConcurrentHashMap<>();
    private final Map<Long, QuizRoom> userRooms = new ConcurrentHashMap<>();

    public QuizRoomManager(QuizSetService quizSets, ScheduledExecutorService scheduler) {
        this(quizSets, scheduler, null,
                () -> ThreadLocalRandom.current().nextInt(100_000, 1_000_000),
                QuizRoom.HOST_RECONNECT_GRACE);
    }

    public QuizRoomManager(QuizSetService quizSets, ScheduledExecutorService scheduler,
                           QuizRoomReportRepository reports) {
        this(quizSets, scheduler, reports,
                () -> ThreadLocalRandom.current().nextInt(100_000, 1_000_000),
                QuizRoom.HOST_RECONNECT_GRACE);
    }

    QuizRoomManager(QuizSetService quizSets, ScheduledExecutorService scheduler,
                    IntSupplier pinSupplier) {
        this(quizSets, scheduler, null, pinSupplier, QuizRoom.HOST_RECONNECT_GRACE);
    }

    QuizRoomManager(QuizSetService quizSets, ScheduledExecutorService scheduler,
                    IntSupplier pinSupplier, Duration hostReconnectGrace) {
        this(quizSets, scheduler, null, pinSupplier, hostReconnectGrace);
    }

    private QuizRoomManager(QuizSetService quizSets, ScheduledExecutorService scheduler,
                            QuizRoomReportRepository reports, IntSupplier pinSupplier,
                            Duration hostReconnectGrace) {
        this.quizSets = quizSets;
        this.scheduler = scheduler;
        this.reports = reports;
        this.pinSupplier = pinSupplier;
        if (hostReconnectGrace == null || hostReconnectGrace.isNegative()
                || hostReconnectGrace.isZero()) {
            throw new IllegalArgumentException("Host reconnect grace must be positive");
        }
        this.hostReconnectGrace = hostReconnectGrace;
    }

    public synchronized void create(ClientHandler host, Payloads.QuizRoomCreateRequest request)
            throws SQLException {
        requireAvailable(host);
        if (request == null || request.durationMinutes() < 1 || request.durationMinutes() > 15) {
            throw new QuizRoomException("INVALID_DURATION");
        }
        Payloads.QuizSetEdit quizSet;
        try {
            quizSet = quizSets.getPublishedForRoom(request.quizSetId());
        } catch (QuizSetException e) {
            throw new QuizRoomException(e.getCode());
        }
        List<Question> questions = snapshot(quizSet);
        String pin = uniquePin();
        QuizRoom room = new QuizRoom(pin, host, quizSet.title(), request.hostPlays(),
                request.durationMinutes() * 60, questions, scheduler, System::nanoTime,
                hostReconnectGrace, this::scheduleCleanup, report -> publishReport(pin, report));
        rooms.put(pin, room);
        userRooms.put(host.getPlayerId(), room);
        LOGGER.info(() -> "quiz_room_created pin=" + maskPin(pin)
                + " hostId=" + host.getPlayerId());
        host.send(new Message(MessageType.QUIZ_ROOM_CREATED,
                Payloads.toJson(new Payloads.QuizRoomCreated(
                        room.lobbyFor(host.getPlayerId())))));
    }

    public synchronized void join(ClientHandler client, String rawPin) {
        requireAvailable(client);
        String pin = normalizePin(rawPin);
        QuizRoom room = rooms.get(pin);
        if (room == null || room.isFinished()) throw new QuizRoomException("ROOM_NOT_FOUND");
        room.join(client);
        userRooms.put(client.getPlayerId(), room);
        LOGGER.info(() -> "quiz_join_completed pin=" + maskPin(pin)
                + " userId=" + client.getPlayerId());
    }

    public void start(ClientHandler client) {
        QuizRoom room = requireCurrent(client);
        room.start(client);
    }

    public void answer(ClientHandler client, Payloads.QuizAnswerData answer) {
        requireCurrent(client).answer(client, answer);
    }

    public void forfeit(ClientHandler client) {
        requireCurrent(client).forfeit(client);
    }

    public void listReports(ClientHandler client, long offset) {
        requireAuthenticated(client);
        if (reports == null) {
            client.send(new Message(MessageType.QUIZ_REPORT_ERROR, "REPORT_STORAGE_UNAVAILABLE"));
            return;
        }
        try {
            client.send(new Message(MessageType.QUIZ_REPORT_LIST_RESULT,
                    Payloads.toJson(reports.listForHost(client.getPlayerId(), offset))));
        } catch (SQLException error) {
            LOGGER.warning("Không thể tải báo cáo Quiz Room của host "
                    + client.getPlayerId() + ": " + error.getMessage());
            client.send(new Message(MessageType.QUIZ_REPORT_ERROR, "DATABASE_ERROR"));
        }
    }

    public void getReport(ClientHandler client, String reportId) {
        requireAuthenticated(client);
        if (reports == null) {
            client.send(new Message(MessageType.QUIZ_REPORT_ERROR, "REPORT_STORAGE_UNAVAILABLE"));
            return;
        }
        try {
            Payloads.QuizRoomHostReport report =
                    reports.findForHost(client.getPlayerId(), reportId);
            if (report == null) {
                client.send(new Message(MessageType.QUIZ_REPORT_ERROR, "REPORT_NOT_FOUND"));
                return;
            }
            client.send(new Message(MessageType.QUIZ_REPORT_GET_RESULT,
                    Payloads.toJson(report)));
        } catch (SQLException error) {
            LOGGER.warning("Không thể tải báo cáo Quiz Room " + reportId
                    + ": " + error.getMessage());
            client.send(new Message(MessageType.QUIZ_REPORT_ERROR, "DATABASE_ERROR"));
        }
    }

    public synchronized void leave(ClientHandler client) {
        QuizRoom room = requireCurrent(client);
        room.leave(client);
        userRooms.remove(client.getPlayerId(), room);
    }

    public void cancel(ClientHandler client) {
        requireCurrent(client).cancelByHost(client);
    }

    public void disconnected(ClientHandler client) {
        QuizRoom room = userRooms.get(client.getPlayerId());
        if (room != null) {
            room.disconnected(client);
        }
    }

    /** Gọi sau LOGIN_OK; room tự gửi snapshot lobby hoặc câu hiện tại. */
    public boolean reconnect(ClientHandler client) {
        QuizRoom room = userRooms.get(client.getPlayerId());
        if (room == null) return false;
        if (room.reconnect(client)) {
            return true;
        }
        userRooms.remove(client.getPlayerId(), room);
        return false;
    }

    public boolean isHostOfLobby(ClientHandler client, String rawPin) {
        String pin;
        try {
            pin = normalizePin(rawPin);
        } catch (QuizRoomException e) {
            return false;
        }
        QuizRoom room = rooms.get(pin);
        return room != null && room == client.getCurrentQuizRoom()
                && room.isLobby() && room.isHost(client.getPlayerId());
    }

    public void joinFromInvite(ClientHandler client, String pin) {
        join(client, pin);
    }

    private void requireAvailable(ClientHandler client) {
        if (!client.isAuthenticated()) throw new QuizRoomException("NOT_AUTHENTICATED");
        if (client.getCurrentRoom() != null || client.isQueued()
                || client.getCurrentQuizRoom() != null
                || userRooms.containsKey(client.getPlayerId())) {
            throw new QuizRoomException("BUSY");
        }
    }

    private QuizRoom requireCurrent(ClientHandler client) {
        QuizRoom room = client.getCurrentQuizRoom();
        if (room == null) throw new QuizRoomException("NOT_IN_ROOM");
        return room;
    }

    private List<Question> snapshot(Payloads.QuizSetEdit quizSet) {
        List<Question> questions = new ArrayList<>();
        for (Payloads.QuizQuestionEdit source : quizSet.questions()) {
            if (source.id() == null || source.id() <= 0) {
                throw new QuizRoomException("INVALID_QUIZ");
            }
            List<Choice> choices = new ArrayList<>();
            for (Payloads.QuizChoiceEdit choice : source.choices()) {
                if (choice.id() == null || choice.id() <= 0) {
                    throw new QuizRoomException("INVALID_QUIZ");
                }
                choices.add(new Choice(choice.id(), source.id(), choice.content(),
                        choice.correct(), choice.position()));
            }
            questions.add(new Question(source.id(), source.content(), quizSet.title(),
                    quizSet.level(), source.explanation(), choices));
        }
        if (questions.size() < 3) throw new QuizRoomException("INVALID_QUIZ");
        return List.copyOf(questions);
    }

    private String uniquePin() {
        for (int attempts = 0; attempts < 100; attempts++) {
            String pin = String.format("%06d", pinSupplier.getAsInt());
            if (!rooms.containsKey(pin)) return pin;
        }
        throw new QuizRoomException("PIN_UNAVAILABLE");
    }

    private String normalizePin(String rawPin) {
        String pin = rawPin == null ? "" : rawPin.trim();
        if (!pin.matches("\\d{6}")) throw new QuizRoomException("INVALID_PIN");
        return pin;
    }

    private void scheduleCleanup(QuizRoom room) {
        scheduler.execute(() -> cleanup(room));
    }

    private synchronized void cleanup(QuizRoom room) {
        rooms.remove(room.getPin(), room);
        for (long userId : room.memberIds()) userRooms.remove(userId, room);
    }

    private void publishReport(String pin, Payloads.QuizRoomHostReport report) {
        QuizRoom room = rooms.get(pin);
        if (room == null) return;
        ClientHandler host = room.connectedMember(room.getHostId());
        try {
            scheduler.execute(() -> {
                boolean stored = false;
                if (reports != null) {
                    try {
                        reports.save(room.getHostId(), report);
                        stored = true;
                    } catch (SQLException error) {
                        LOGGER.warning("Không thể lưu báo cáo Quiz Room pin="
                                + maskPin(pin) + ": " + error.getMessage());
                    }
                }
                if (host != null && host.isConnected()) {
                    host.send(new Message(MessageType.QUIZ_ROOM_HOST_REPORT,
                            Payloads.toJson(report)));
                    if (!stored) {
                        host.send(new Message(MessageType.QUIZ_REPORT_ERROR,
                                reports == null ? "REPORT_STORAGE_UNAVAILABLE" : "DATABASE_ERROR"));
                    }
                }
            });
        } catch (RejectedExecutionException error) {
            LOGGER.warning("Không thể lập lịch lưu báo cáo Quiz Room pin=" + maskPin(pin));
            if (host != null && host.isConnected()) {
                host.send(new Message(MessageType.QUIZ_ROOM_HOST_REPORT,
                        Payloads.toJson(report)));
                host.send(new Message(MessageType.QUIZ_REPORT_ERROR, "DATABASE_ERROR"));
            }
        }
    }

    private static void requireAuthenticated(ClientHandler client) {
        if (!client.isAuthenticated()) throw new QuizRoomException("NOT_AUTHENTICATED");
    }

    public int activeRoomCount() { return rooms.size(); }

    public void shutdown() {
        List<QuizRoom> active = List.copyOf(rooms.values());
        active.forEach(QuizRoom::shutdown);
        rooms.clear();
        userRooms.clear();
    }
}
