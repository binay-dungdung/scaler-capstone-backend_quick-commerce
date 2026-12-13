package com.binaydungdung.quickcommerce.audit.repositories;

import com.binaydungdung.quickcommerce.audit.api.AuditCursor;
import com.binaydungdung.quickcommerce.audit.api.AuditRecordDetails;
import com.binaydungdung.quickcommerce.audit.api.AuditSearch;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Plain SQL rather than JPA: records are only inserted and read, the table's key is (occurred_at, id) because it is
 * partitioned, and a search builds its WHERE clause from the filters it was given. Every search sorts by
 * (occurred_at DESC, id DESC), the order of the indexes, and pages by the last row's values.
 */
public class AuditRecordRepository {

    private static final TypeReference<Map<String, String>> DETAILS = new TypeReference<>() {
    };

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper json;

    public AuditRecordRepository(NamedParameterJdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Returns false when the record is already stored. */
    public boolean insertIfAbsent(AuditRecorded record, Instant recordedAt) {
        MapSqlParameterSource row = new MapSqlParameterSource()
                .addValue("id", record.eventId())
                .addValue("occurredAt", Timestamp.from(record.occurredAt()))
                .addValue("recordedAt", Timestamp.from(recordedAt))
                .addValue("action", record.action())
                .addValue("actorType", record.actor().type().name())
                .addValue("actorId", record.actor().accountId())
                .addValue("targetType", record.target().type())
                .addValue("targetId", record.target().id())
                .addValue("details", write(record.details()))
                .addValue("ipAddress", record.ipAddress())
                .addValue("userAgent", record.userAgent());
        return jdbc.update("""
                INSERT INTO audit.records (id, occurred_at, recorded_at, action, actor_type, actor_id, target_type,
                                           target_id, details, ip_address, user_agent)
                VALUES (:id, :occurredAt, :recordedAt, :action, :actorType, :actorId, :targetType, :targetId,
                        CAST(:details AS JSONB), :ipAddress, :userAgent)
                ON CONFLICT DO NOTHING""", row) == 1;
    }

    /** Up to limit records, newest first. */
    public List<AuditRecordDetails> search(AuditSearch search, int limit) {
        List<String> where = new ArrayList<>();
        MapSqlParameterSource parameters = new MapSqlParameterSource("limit", limit);
        if (search.actorId() != null) {
            where.add("actor_id = :actorId");
            parameters.addValue("actorId", search.actorId());
        }
        if (search.targetType() != null) {
            where.add("target_type = :targetType");
            parameters.addValue("targetType", search.targetType());
        }
        if (search.targetId() != null) {
            where.add("target_id = :targetId");
            parameters.addValue("targetId", search.targetId());
        }
        if (search.action() != null) {
            where.add("action = :action");
            parameters.addValue("action", search.action());
        }
        if (search.from() != null) {
            where.add("occurred_at >= :from");
            parameters.addValue("from", Timestamp.from(search.from()));
        }
        if (search.to() != null) {
            where.add("occurred_at < :to");
            parameters.addValue("to", Timestamp.from(search.to()));
        }
        AuditCursor after = search.after();
        if (after != null) {
            where.add("(occurred_at, id) < (:afterOccurredAt, :afterId)");
            parameters.addValue("afterOccurredAt", Timestamp.from(after.occurredAt()));
            parameters.addValue("afterId", after.id());
        }
        String sql = "SELECT * FROM audit.records"
                + (where.isEmpty() ? "" : " WHERE " + String.join(" AND ", where))
                + " ORDER BY occurred_at DESC, id DESC LIMIT :limit";
        return jdbc.query(sql, parameters, rowMapper());
    }

    private RowMapper<AuditRecordDetails> rowMapper() {
        return (rs, rowNumber) -> new AuditRecordDetails(
                rs.getObject("id", UUID.class),
                instant(rs, "occurred_at"),
                instant(rs, "recorded_at"),
                rs.getString("action"),
                rs.getString("actor_type"),
                rs.getObject("actor_id", UUID.class),
                rs.getString("target_type"),
                rs.getString("target_id"),
                read(rs.getString("details")),
                rs.getString("ip_address"),
                rs.getString("user_agent"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant();
    }

    private String write(Map<String, String> details) {
        try {
            return json.writeValueAsString(details);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not write the details of an audit record", e);
        }
    }

    private Map<String, String> read(String details) {
        try {
            return json.readValue(details, DETAILS);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not read the details of an audit record", e);
        }
    }
}
