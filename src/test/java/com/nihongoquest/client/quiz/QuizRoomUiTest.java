package com.nihongoquest.client.quiz;

import com.nihongoquest.common.protocol.Payloads;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuizRoomUiTest {

    @Test
    void roleConnectionCountAndPendingRequestControlStart() {
        Payloads.QuizLobbyData eligible = lobby(true, true, true);
        assertTrue(QuizRoomUi.canHostStart(eligible, false));
        assertFalse(QuizRoomUi.canHostStart(eligible, true));
        assertFalse(QuizRoomUi.canHostStart(lobby(false, true, true), false));
        assertFalse(QuizRoomUi.canHostStart(lobby(true, true, false), false));
        Payloads.QuizLobbyData started = new Payloads.QuizLobbyData(eligible.pin(), eligible.title(),
                eligible.hostUsername(), eligible.currentUserHost(), eligible.hostPlays(),
                true, eligible.playerCount(), eligible.members());
        assertFalse(QuizRoomUi.canHostStart(started, false));
    }

    @Test
    void lobbyExplainsHostReconnectGraceWhenHostIsOffline() {
        List<Payloads.QuizLobbyPlayer> members = List.of(
                new Payloads.QuizLobbyPlayer(1, "host", true, false, false),
                new Payloads.QuizLobbyPlayer(2, "player1", false, true, true));
        Payloads.QuizLobbyData lobby = new Payloads.QuizLobbyData("123456", "Demo", "host",
                false, false, false, 1, members);

        assertTrue(QuizRoomUi.lobbyStatus(lobby, false).contains("2 phút"));
    }

    @Test
    void quizResultDistinguishesWinLossDrawAndForfeit() {
        List<Payloads.QuizLeaderboardEntry> entries = List.of(
                new Payloads.QuizLeaderboardEntry(1, 1, "winner", 1000, 1, true),
                new Payloads.QuizLeaderboardEntry(2, 2, "loser", 500, 1, true));
        assertEquals("CHIẾN THẮNG!", QuizRoomUi.resultText(entries, List.of(), 1));
        assertEquals("THUA CUỘC", QuizRoomUi.resultText(entries, List.of(), 2));

        List<Payloads.QuizLeaderboardEntry> draw = List.of(
                new Payloads.QuizLeaderboardEntry(1, 1, "first", 1000, 1, true),
                new Payloads.QuizLeaderboardEntry(1, 2, "second", 1000, 1, true));
        assertEquals("HÒA!", QuizRoomUi.resultText(draw, List.of(), 1));
        assertEquals("HÒA!", QuizRoomUi.resultText(draw, List.of(), 2));

        assertEquals("THUA CUỘC", QuizRoomUi.resultText(entries, List.of(1L), 1));
    }

    private static Payloads.QuizLobbyData lobby(boolean host,
                                                boolean firstConnected,
                                                boolean secondConnected) {
        List<Payloads.QuizLobbyPlayer> members = List.of(
                new Payloads.QuizLobbyPlayer(1, "host", true, false, true),
                new Payloads.QuizLobbyPlayer(2, "player1", false, true, firstConnected),
                new Payloads.QuizLobbyPlayer(3, "player2", false, true, secondConnected));
        return new Payloads.QuizLobbyData("123456", "Demo", "host", host,
                false, false, 2, members);
    }
}
