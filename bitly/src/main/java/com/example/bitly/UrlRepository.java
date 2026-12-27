package com.example.bitly;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class UrlRepository {
    private final JdbcTemplate jdbc;

    public UrlRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The primary key, not a prior existence check, makes insertion atomic. */
    public boolean insert(UrlMapping mapping) {
        try {
            jdbc.update("""
                    INSERT INTO url_mapping (code, long_url, created_at, expires_at)
                    VALUES (?, ?, ?, ?)
                    """,
                    mapping.code(), mapping.longUrl(),
                    atUtc(mapping.createdAt()), atUtc(mapping.expiresAt()));
            return true;
        } catch (DuplicateKeyException collision) {
            return false;
        }
    }

    public Optional<UrlMapping> find(String code) {
        return jdbc.query("""
                SELECT code, long_url, created_at, expires_at
                FROM url_mapping WHERE code = ?
                """, this::mapRow, code).stream().findFirst();
    }

    private UrlMapping mapRow(ResultSet row, int rowNumber) throws SQLException {
        return new UrlMapping(
                row.getString("code"),
                row.getString("long_url"),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                toInstant(row.getObject("expires_at", OffsetDateTime.class)));
    }

    private static OffsetDateTime atUtc(Instant time) {
        return time == null ? null : time.atOffset(ZoneOffset.UTC);
    }

    private static Instant toInstant(OffsetDateTime time) {
        return time == null ? null : time.toInstant();
    }
}
