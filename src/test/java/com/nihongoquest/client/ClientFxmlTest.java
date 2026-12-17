package com.nihongoquest.client;

import com.nihongoquest.client.layout.AuthenticatedRoute;
import com.nihongoquest.client.layout.AuthenticatedShellController;
import com.nihongoquest.client.network.GameClient;
import com.nihongoquest.client.quiz.QuizRoomReportController;
import com.nihongoquest.server.dashboard.DashboardController;
import com.nihongoquest.common.protocol.Message;
import com.nihongoquest.common.protocol.MessageType;
import com.nihongoquest.common.protocol.Payloads;
import com.nihongoquest.ui.FontLoader;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.concurrent.CountDownLatch;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClientFxmlTest {

    @BeforeAll
    static void startJavaFx() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        Platform.startup(started::countDown);
        if (!started.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("JavaFX không khởi động đúng hạn");
        }
    }

    @AfterAll
    static void stopJavaFx() {
        Platform.exit();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "/client/auth/login.fxml",
            "/client/layout/authenticated-shell.fxml",
            "/client/home/home.fxml",
            "/client/profile/profile.fxml",
            "/client/leaderboard/leaderboard.fxml",
            "/client/history/match-history.fxml",
            "/client/friend/friends.fxml",
            "/client/quiz/quiz-set-list.fxml",
            "/client/quiz/quiz-set-editor.fxml",
            "/client/quiz/quiz-room-menu.fxml",
            "/client/quiz/quiz-room-report.fxml",
            "/client/quiz/quiz-lobby.fxml",
            "/client/quiz/quiz-battle.fxml",
            "/client/quiz/proctor-dashboard.fxml",
            "/client/ranked/matchmaking/matchmaking.fxml",
            "/client/ranked/battle/battle.fxml",
            "/client/ranked/battle/result.fxml"
    })
    void loadsClientScreen(String resource) throws Exception {
        loadScreen(resource, "/client/shared/style.css");
    }

    @Test
    void loadsServerDashboard() throws Exception {
        loadScreen("/server/dashboard/server-dashboard.fxml",
                "/server/dashboard/server-dashboard.css");
    }

    @Test
    void quizScreensExposeHostHistoryAndEndOfRoomControls() throws Exception {
        FutureTask<boolean[]> check = new FutureTask<>(() -> {
            FXMLLoader menuLoader = new FXMLLoader(ClientFxmlTest.class.getResource(
                    "/client/quiz/quiz-room-menu.fxml"));
            menuLoader.load();
            FXMLLoader battleLoader = new FXMLLoader(ClientFxmlTest.class.getResource(
                    "/client/quiz/quiz-battle.fxml"));
            battleLoader.load();
            return new boolean[] {
                    menuLoader.getNamespace().get("reloadButton") != null,
                    battleLoader.getNamespace().get("gameArea") != null,
                    battleLoader.getNamespace().get("forfeitButton") != null,
                    battleLoader.getNamespace().get("resultArea") != null,
                    battleLoader.getNamespace().get("resultLeaderboardList") != null
            };
        });
        Platform.runLater(check);
        boolean[] controls = check.get(10, TimeUnit.SECONDS);
        for (boolean present : controls) assertTrue(present);
    }

    @Test
    void quizRoomReportExplainsMetricsAndRendersStructuredResults() throws Exception {
        FutureTask<boolean[]> check = new FutureTask<>(() -> {
            FXMLLoader loader = new FXMLLoader(ClientFxmlTest.class.getResource(
                    "/client/quiz/quiz-room-report.fxml"));
            Parent root = loader.load();
            Scene scene = new Scene(root, 760, 600);
            scene.getStylesheets().add(ClientFxmlTest.class.getResource(
                    "/client/shared/style.css").toExternalForm());
            root.applyCss();
            root.layout();

            Payloads.QuizRoomHostReport report = new Payloads.QuizRoomHostReport(
                    "report-id", "123456", "Demo N5", 1_000, 29_000,
                    180, 28, "FORFEIT",
                    List.of(new Payloads.QuizRoomPlayerStats(7, "player1", 1, 1400,
                            12, 10, 9, 1, 90, 600, false, true)),
                    List.of(new Payloads.QuizRoomQuestionStats(15, 1, "たべる có nghĩa là gì?",
                            2, 2, 1, 1, 0, 50, 1000,
                            List.of(new Payloads.QuizRoomChoiceStats(1, 1, "Ăn", true, 1),
                                    new Payloads.QuizRoomChoiceStats(2, 2, "Uống", false, 1)))));
            QuizRoomReportController controller = loader.getController();
            controller.setSession(new com.nihongoquest.client.network.GameClient(), report);
            root.applyCss();
            root.layout();

            GridPane overview = (GridPane) root.lookup("#overviewGrid");
            GridPane playerHeader = (GridPane) root.lookup("#playerHeader");
            VBox playerSection = (VBox) root.lookup("#playerSection");
            VBox questionSection = (VBox) root.lookup("#questionSection");
            VBox playerRows = (VBox) root.lookup("#playerRows");
            VBox questionCards = (VBox) root.lookup("#questionCards");
            Label endReason = (Label) root.lookup("#endReasonLabel");
            Label summary = (Label) root.lookup("#summaryLabel");
            boolean[] structure = {
                    overview.getChildren().size() == 4,
                    playerHeader.getChildren().size() == 6,
                    playerSection.isVisible(),
                    questionSection.isVisible(),
                    playerRows.getChildren().size() == 1,
                    questionCards.getChildren().size() == 1
            };
            boolean clearLabels = "KẾT THÚC DO ĐẦU HÀNG".equals(endReason.getText())
                    && summary.getText().contains("28 giây / giới hạn 3 phút");
            boolean choiceBars = questionCards.getChildren().getFirst()
                    .lookupAll(".progress-bar").size() == 2;
            return new boolean[] {structure[0], structure[1], structure[2], structure[3],
                    structure[4], structure[5], clearLabels, choiceBars};
        });
        Platform.runLater(check);
        boolean[] result = check.get(10, TimeUnit.SECONDS);
        assertTrue(result[0], "expected 4 overview cards");
        assertTrue(result[1], "expected 6 player table headings");
        assertTrue(result[2], "expected player section to be visible");
        assertTrue(result[3], "expected question section to be visible");
        assertTrue(result[4], "expected one player result row");
        assertTrue(result[5], "expected one question card");
        assertTrue(result[6], "expected translated end reason and readable duration");
        assertTrue(result[7], "expected a response bar for each answer choice");
    }

    @Test
    void quizRoomReportHistoryShowsMatchesWithoutOpeningOneUntilSelected() throws Exception {
        FutureTask<ReportFixture> load = new FutureTask<>(() -> {
            FXMLLoader loader = new FXMLLoader(ClientFxmlTest.class.getResource(
                    "/client/quiz/quiz-room-report.fxml"));
            Parent root = loader.load();
            new Scene(root, 760, 600);
            BorderPane reportLayout = (BorderPane) root;
            assertNotNull(reportLayout.getTop(),
                    "the host match-history panel must remain in the report screen");
            root.applyCss();
            root.layout();
            StubGameClient client = new StubGameClient();
            QuizRoomReportController controller = loader.getController();
            controller.setSession(client, null);
            return new ReportFixture(root, client);
        });
        Platform.runLater(load);
        ReportFixture fixture = load.get(10, TimeUnit.SECONDS);
        assertEquals(List.of(0L), fixture.client().historyOffsets);

        List<Payloads.QuizRoomReportSummary> summaries = List.of(
                new Payloads.QuizRoomReportSummary(
                        "report-new", "123456", "Trận mới", 2_000, 30, 2, "TIME_LIMIT"),
                new Payloads.QuizRoomReportSummary(
                        "report-old", "654321", "Trận cũ", 1_000, 45, 3, "FORFEIT"));
        fixture.client().redispatch(new Message(MessageType.QUIZ_REPORT_LIST_RESULT,
                Payloads.toJson(new Payloads.QuizRoomReportListData(summaries, 2, true))));
        awaitJavaFx();

        ListView<?> history = (ListView<?>) fixture.root().lookup("#historyList");
        Button loadMore = (Button) fixture.root().lookup("#loadMoreButton");
        GridPane overview = (GridPane) fixture.root().lookup("#overviewGrid");
        assertEquals(2, history.getItems().size());
        assertTrue(history.isVisible());
        assertTrue(history.getHeight() >= 100,
                "the history list must have visible height after layout");
        assertNull(history.getSelectionModel().getSelectedItem(),
                "loading history must not select the newest match");
        assertTrue(loadMore.isVisible(), "more than one history page should be available");
        assertFalse(overview.isVisible(), "no report details should be shown before selection");
        assertTrue(fixture.client().reportIds.isEmpty(),
                "history loading must not request report details");

        Platform.runLater(() -> history.getSelectionModel().select(1));
        awaitJavaFx();
        assertEquals(List.of("report-old"), fixture.client().reportIds);

        fixture.client().redispatch(new Message(MessageType.QUIZ_REPORT_GET_RESULT,
                Payloads.toJson(emptyReport("report-old", "654321", "Trận cũ"))));
        awaitJavaFx();
        assertTrue(overview.isVisible());
        assertEquals("Trận cũ", ((Label) fixture.root().lookup("#titleLabel")).getText());

        Platform.runLater(loadMore::fire);
        awaitJavaFx();
        assertEquals(List.of(0L, 2L), fixture.client().historyOffsets);
        fixture.client().redispatch(new Message(MessageType.QUIZ_REPORT_LIST_RESULT,
                Payloads.toJson(new Payloads.QuizRoomReportListData(
                        List.of(new Payloads.QuizRoomReportSummary(
                                "report-older", "111111", "Trận cũ hơn",
                                500, 60, 2, "TIME_LIMIT")),
                        3, false))));
        awaitJavaFx();
        assertEquals(3, history.getItems().size());
        assertFalse(loadMore.isVisible(), "load more should hide after the final page");
    }

    @Test
    void shellMarksActiveRouteAndHidesChromeDuringGameplay() throws Exception {
        FutureTask<boolean[]> check = new FutureTask<>(() -> {
            FXMLLoader loader = new FXMLLoader(ClientFxmlTest.class.getResource(
                    "/client/layout/authenticated-shell.fxml"));
            Parent root = loader.load();
            AuthenticatedShellController controller = loader.getController();
            Button matchmakingButton = (Button) root.lookup("#matchmakingButton");
            VBox sidebar = (VBox) root.lookup("#sidebar");

            controller.showContent(new Pane(), "Đấu hạng 1v1", "",
                    AuthenticatedRoute.MATCHMAKING, true);
            boolean matchmakingActive = matchmakingButton.getStyleClass().contains("active");
            boolean sidebarVisible = sidebar.isVisible() && sidebar.isManaged();

            controller.showContent(new Pane(), "Đấu trường", "",
                    AuthenticatedRoute.BATTLE, false);
            boolean gameplayHidden = !sidebar.isVisible() && !sidebar.isManaged();
            return new boolean[] {matchmakingActive, sidebarVisible, gameplayHidden};
        });
        Platform.runLater(check);

        boolean[] result = check.get(10, TimeUnit.SECONDS);
        assertTrue(result[0]);
        assertTrue(result[1]);
        assertTrue(result[2]);
    }

    @Test
    void proctorDashboardRendersTwentyTilesAndFiltersAndZooms() throws Exception {
        FutureTask<boolean[]> check = new FutureTask<>(() -> {
            FXMLLoader loader = new FXMLLoader(ClientFxmlTest.class.getResource(
                    "/client/quiz/proctor-dashboard.fxml"));
            Parent root = loader.load();
            new Scene(root, 980, 680); root.applyCss(); root.layout();
            var controller = loader.getController();
            List<Payloads.QuizLobbyPlayer> players = new ArrayList<>();
            for (int i = 0; i < 20; i++) players.add(new Payloads.QuizLobbyPlayer(
                    i + 2, "player" + i, false, true, true,
                    Payloads.CameraStatus.READY, Payloads.CalibrationStatus.READY, i % 2));
            Payloads.QuizLobbyData lobby = new Payloads.QuizLobbyData("123456", "Demo",
                    "host", true, false, true, true, 20, players);
            var update = controller.getClass().getDeclaredMethod("updateLobby",
                    Payloads.QuizLobbyData.class);
            update.setAccessible(true);
            update.invoke(controller, lobby);
            TilePane grid = (TilePane) root.lookup("#cameraGrid");
            boolean twenty = grid.getChildren().size() == 20;
            @SuppressWarnings("unchecked")
            ComboBox<String> filter = (ComboBox<String>) root.lookup("#filterBox");
            filter.getSelectionModel().select("Đang cảnh báo");
            boolean filtered = grid.getChildren().size() == 10;
            filter.getSelectionModel().select("Tất cả");
            grid.getChildren().getFirst().getOnMouseClicked().handle(null);
            boolean zoomed = grid.getChildren().size() == 1
                    && grid.getPrefTileWidth() == 800;
            return new boolean[]{twenty, filtered, zoomed};
        });
        Platform.runLater(check);
        boolean[] result = check.get(10, TimeUnit.SECONDS);
        assertTrue(result[0]); assertTrue(result[1]); assertTrue(result[2]);
    }

    @Test
    void headingResolvesToBundledNunito() throws Exception {
        FutureTask<String> check = new FutureTask<>(() -> {
            FontLoader.loadAll();
            Label label = new Label("Sakura");
            label.getStyleClass().add("title");
            StackPane root = new StackPane(label);
            Scene scene = new Scene(root, 320, 120);
            scene.getStylesheets().add(ClientFxmlTest.class.getResource(
                    "/client/shared/style.css").toExternalForm());
            root.applyCss();
            root.layout();
            return label.getFont().getFamily() + "|" + label.getFont().getStyle();
        });
        Platform.runLater(check);
        String font = check.get(10, TimeUnit.SECONDS);
        assertTrue(font.startsWith("Nunito"), "Heading phải dùng Nunito: " + font);
    }

    @Test
    void shellMarksHomeActiveAndKeepsSidebarVisible() throws Exception {
        FutureTask<boolean[]> check = new FutureTask<>(() -> {
            FXMLLoader loader = new FXMLLoader(ClientFxmlTest.class.getResource(
                    "/client/layout/authenticated-shell.fxml"));
            Parent root = loader.load();
            AuthenticatedShellController controller = loader.getController();
            Button homeButton = (Button) root.lookup("#homeButton");
            VBox sidebar = (VBox) root.lookup("#sidebar");
            assertNotNull(homeButton, "Shell phải có nút Trang chủ");

            controller.showContent(new Pane(), "Trang chủ", "",
                    AuthenticatedRoute.HOME, true);
            return new boolean[]{
                    homeButton.getStyleClass().contains("active"),
                    sidebar.isVisible() && sidebar.isManaged()};
        });
        Platform.runLater(check);

        boolean[] result = check.get(10, TimeUnit.SECONDS);
        assertTrue(result[0]);
        assertTrue(result[1]);
    }

    @Test
    void phaseTwoScreensRenderSakuraBlocks() throws Exception {
        FutureTask<boolean[]> check = new FutureTask<>(() -> {
            Parent login = loadStyled("/client/auth/login.fxml");
            boolean loginOk = login.lookup(".auth-brand-panel") != null
                    && login.lookup(".auth-scroll") != null
                    && login.lookup("#serverConfigPane") != null
                    && login.lookup(".connection-status-pill") != null;

            Parent home = loadStyled("/client/home/home.fxml");
            boolean homeOk = home.lookup(".home-hero-card") != null
                    && home.lookupAll(".home-mode-card").size() == 3
                    && home.lookupAll(".home-stat").size() == 3;

            Parent menu = loadStyled("/client/quiz/quiz-room-menu.fxml");
            boolean menuOk = menu.lookupAll(".quiz-action-card").size() == 2
                    && menu.lookup(".quiz-steps-bar") != null
                    && menu.lookup(".quiz-step-divider") != null
                    && menu.lookup(".pin-field") != null;

            Parent lobby = loadStyled("/client/quiz/quiz-lobby.fxml");
            boolean lobbyOk = lobby.lookup(".lobby-player-list") != null
                    && lobby.lookup("#cameraPanel") != null
                    && lobby.lookup(".lobby-pin-panel") != null
                    && lobby.lookup(".lobby-action-bar") != null;

            Parent battle = loadStyled("/client/quiz/quiz-battle.fxml");
            boolean battleOk = battle.lookup(".battle-hud") != null
                    && battle.lookup(".question-card") != null
                    && battle.lookup(".battle-side-panel") != null
                    && battle.lookupAll(".answer-button").size() == 4
                    && battle.lookupAll(".answer-letter").size() == 4;
            return new boolean[]{loginOk, homeOk, menuOk, lobbyOk, battleOk};
        });
        Platform.runLater(check);

        boolean[] result = check.get(10, TimeUnit.SECONDS);
        assertTrue(result[0], "Login thiếu khối brand/cấu hình server");
        assertTrue(result[1], "Trang chủ thiếu hero hoặc 3 mode card");
        assertTrue(result[2], "Quiz Room thiếu action card/bước/PIN field");
        assertTrue(result[3], "Lobby thiếu player list/camera/action bar");
        assertTrue(result[4], "Battle thiếu HUD/question/4 đáp án");
    }

    private static Parent loadStyled(String resource) {
        try {
            FXMLLoader loader = new FXMLLoader(ClientFxmlTest.class.getResource(resource));
            Parent root = loader.load();
            Scene scene = new Scene(root, 1180, 720);
            scene.getStylesheets().add(ClientFxmlTest.class.getResource(
                    "/client/shared/style.css").toExternalForm());
            root.applyCss();
            root.layout();
            return root;
        } catch (Exception e) {
            throw new IllegalStateException("Không load được " + resource, e);
        }
    }

    private void loadScreen(String resource, String stylesheet) throws Exception {
        FutureTask<Parent> load = new FutureTask<>(() -> {
            FXMLLoader loader = new FXMLLoader(ClientFxmlTest.class.getResource(resource));
            try {
                Parent root = loader.load();
                Scene scene = new Scene(root, 980, 680);
                scene.getStylesheets().add(
                        ClientFxmlTest.class.getResource(stylesheet).toExternalForm());
                root.applyCss();
                root.layout();
                return root;
            } finally {
                if (loader.getController() instanceof DashboardController dashboard) {
                    dashboard.shutdown();
                }
            }
        });
        Platform.runLater(load);

        assertNotNull(load.get(10, TimeUnit.SECONDS));
    }

    private static void awaitJavaFx() throws Exception {
        FutureTask<Void> barrier = new FutureTask<>(() -> null);
        Platform.runLater(barrier);
        barrier.get(10, TimeUnit.SECONDS);
    }

    private static Payloads.QuizRoomHostReport emptyReport(String id, String pin, String title) {
        return new Payloads.QuizRoomHostReport(
                id, pin, title, 1_000, 2_000, 180, 1, "TIME_LIMIT",
                List.of(), List.of());
    }

    private record ReportFixture(Parent root, StubGameClient client) { }

    private static final class StubGameClient extends GameClient {
        private final List<Long> historyOffsets = new ArrayList<>();
        private final List<String> reportIds = new ArrayList<>();

        @Override public boolean isConnected() { return true; }
        @Override public void listQuizRoomReports(long offset) { historyOffsets.add(offset); }
        @Override public void getQuizRoomReport(String reportId) { reportIds.add(reportId); }
    }
}
