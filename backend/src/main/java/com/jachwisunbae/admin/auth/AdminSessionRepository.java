package com.jachwisunbae.admin.auth;

import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class AdminSessionRepository {

    private final JdbcTemplate jdbc;

    AdminSessionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Account> account(String id) {
        return jdbc.query("""
                SELECT code_hash, enabled, session_version FROM admin_accounts WHERE admin_id = ?
                """, (rs, row) -> new Account(rs.getString(1), rs.getBoolean(2), rs.getLong(3)), id)
                .stream().findFirst();
    }

    boolean create(byte[] digest, String id, Account account, Session session) {
        return jdbc.update("""
                INSERT INTO admin_sessions (token_digest, admin_id, session_version, expires_at, idle_expires_at)
                SELECT ?, admin_id, session_version, ?, ? FROM admin_accounts
                WHERE admin_id = ? AND enabled = TRUE AND session_version = ? AND code_hash = ?
                """, digest, session.expiresAt(), session.idleExpiresAt(), id, account.version(),
                account.codeHash()) == 1;
    }

    Optional<Session> find(byte[] digest, LocalDateTime now) {
        return jdbc.query("""
                SELECT a.admin_id, s.expires_at, s.idle_expires_at
                FROM admin_sessions s JOIN admin_accounts a ON a.admin_id = s.admin_id
                WHERE s.token_digest = ? AND a.enabled = TRUE AND a.session_version = s.session_version
                    AND s.expires_at > ? AND s.idle_expires_at > ?
                """, (rs, row) -> new Session(rs.getString(1), rs.getObject(2, LocalDateTime.class),
                rs.getObject(3, LocalDateTime.class)), digest, now, now).stream().findFirst();
    }

    void extendIdle(byte[] digest, LocalDateTime now, LocalDateTime nextIdle) {
        jdbc.update("""
                UPDATE admin_sessions SET idle_expires_at = LEAST(expires_at, ?)
                WHERE token_digest = ? AND idle_expires_at > ? AND idle_expires_at < ?
                """, nextIdle, digest, now, nextIdle);
    }

    void delete(byte[] digest) {
        jdbc.update("DELETE FROM admin_sessions WHERE token_digest = ?", digest);
    }

    void deleteExpired(LocalDateTime now) {
        jdbc.update("DELETE FROM admin_sessions WHERE idle_expires_at <= ? LIMIT 1000", now);
    }

    record Account(String codeHash, boolean enabled, long version) {
    }

    record Session(String adminId, LocalDateTime expiresAt, LocalDateTime idleExpiresAt) {
    }
}
