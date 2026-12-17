package com.nihongoquest.server.quizroom;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nihongoquest.common.protocol.Payloads;
import com.nihongoquest.server.database.Database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Persistent, host-owned post-game Quiz Room reports. */
public class QuizRoomReportRepository {
    public static final int PAGE_SIZE = 50;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final Database database;

    public QuizRoomReportRepository(Database database) {
        this.database = database;
    }

    public void save(long hostId, Payloads.QuizRoomHostReport report) throws SQLException {
        String sql = """
                INSERT INTO quiz_room_reports
                    (report_id, host_id, pin, title, started_at, finished_at,
                     configured_duration_seconds, elapsed_seconds, end_reason, report_data)
                VALUES (?, ?, ?, ?, to_timestamp(? / 1000.0), to_timestamp(? / 1000.0),
                        ?, ?, ?, ?::jsonb)
                """;
        try (Connection connection = database.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            statement.setObject(1, UUID.fromString(report.reportId()));
            statement.setLong(2, hostId);
            statement.setString(3, report.pin());
            statement.setString(4, report.title());
            statement.setLong(5, report.startedAtEpochMillis());
            statement.setLong(6, report.finishedAtEpochMillis());
            statement.setInt(7, report.configuredDurationSeconds());
            statement.setInt(8, report.elapsedSeconds());
            statement.setString(9, report.endReason());
            statement.setString(10, MAPPER.valueToTree(report).toString());
            statement.executeUpdate();
        }
    }

    public Payloads.QuizRoomReportListData listForHost(long hostId, long offset)
            throws SQLException {
        if (offset < 0) throw new IllegalArgumentException("Report history offset cannot be negative");
        String sql = """
                SELECT report_id, pin, title,
                       (extract(epoch FROM finished_at) * 1000)::BIGINT AS finished_at_ms,
                       elapsed_seconds, jsonb_array_length(report_data -> 'players') AS player_count,
                       end_reason
                FROM quiz_room_reports
                WHERE host_id = ?
                ORDER BY finished_at DESC, report_id
                LIMIT ? OFFSET ?
                """;
        try (Connection connection = database.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            statement.setLong(1, hostId);
            statement.setInt(2, PAGE_SIZE + 1);
            statement.setLong(3, offset);
            try (ResultSet result = statement.executeQuery()) {
                List<Payloads.QuizRoomReportSummary> reports = new ArrayList<>();
                while (result.next()) {
                    reports.add(new Payloads.QuizRoomReportSummary(
                            result.getString("report_id"),
                            result.getString("pin"),
                            result.getString("title"),
                            result.getLong("finished_at_ms"),
                            result.getInt("elapsed_seconds"),
                            result.getInt("player_count"),
                            result.getString("end_reason")));
                }
                boolean hasMore = reports.size() > PAGE_SIZE;
                if (hasMore) reports.remove(reports.size() - 1);
                return new Payloads.QuizRoomReportListData(
                        reports, offset + reports.size(), hasMore);
            }
        }
    }

    public Payloads.QuizRoomHostReport findForHost(long hostId, String rawReportId)
            throws SQLException {
        UUID reportId;
        try {
            reportId = UUID.fromString(rawReportId);
        } catch (IllegalArgumentException | NullPointerException error) {
            return null;
        }
        String sql = """
                SELECT report_data::text AS report_data
                FROM quiz_room_reports
                WHERE host_id = ? AND report_id = ?
                """;
        try (Connection connection = database.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            statement.setLong(1, hostId);
            statement.setObject(2, reportId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) return null;
                JsonNode payload = MAPPER.readTree(result.getString("report_data"));
                return MAPPER.treeToValue(payload, Payloads.QuizRoomHostReport.class);
            } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
                throw new SQLException("Stored Quiz Room report is invalid", error);
            }
        }
    }
}
