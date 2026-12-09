package com.example.homework.notification.persistence;

import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.domain.DispatchStatus;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class DispatchRepository {
    private static final RowMapper<Dispatch> ROW_MAPPER = (rs, rowNum) -> new Dispatch(
            rs.getLong("id"),
            rs.getString("tp"),
            rs.getString("tgt"),
            rs.getString("pld"),
            DispatchStatus.fromCode(rs.getString("st")),
            rs.getInt("fc"),
            rs.getInt("dc"),
            "Y".equals(rs.getString("bl")) ? "Y" : "N",
            rs.getString("lm"),
            rs.getTimestamp("crt"),
            rs.getTimestamp("upd"));

    private final JdbcTemplate jdbcTemplate;

    DispatchRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public int lockStateAndGetFailureCount() {
        return jdbcTemplate.queryForObject(
                "select failure_count from dispatch_state where id = 1 for update", Integer.class);
    }

    public int countAttemptsSince(String target, Instant cutoff) {
        return jdbcTemplate.queryForObject("""
                select count(*) from ntf_tx
                where tgt = ? and crt >= ?
                """, Integer.class, target, Timestamp.from(cutoff));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Dispatch recordDispatch(String type, String target, String payload, Instant startedAt,
                               DispatchStatus status, int failureCount, String message) {
        jdbcTemplate.update("""
                update dispatch_state set failure_count = ?, dispatch_count = dispatch_count + 1 where id = 1
                """, failureCount);
        int dispatchCount = jdbcTemplate.queryForObject(
                "select dispatch_count from dispatch_state where id = 1", Integer.class);
        long id = jdbcTemplate.queryForObject("select next value for ntf_tx_id_seq", Long.class);
        String detail = message != null && message.length() > 255 ? message.substring(0, 255) : message;

        jdbcTemplate.update("""
                insert into ntf_tx(id, tp, tgt, pld, st, fc, dc, bl, lm, crt, upd)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, type, target, payload, status.code(), failureCount, dispatchCount,
                "N", detail, Timestamp.from(startedAt), new Timestamp(System.currentTimeMillis()));
        return findById(id);
    }

    private Dispatch findById(long id) {
        return jdbcTemplate.queryForObject("select * from ntf_tx where id = ?", ROW_MAPPER, id);
    }

    public Dispatch findLatestDispatch() {
        return jdbcTemplate.query("select * from ntf_tx order by id desc limit 1", ROW_MAPPER)
                .stream().findFirst().orElse(null);
    }

    public List<Dispatch> getHistory() {
        return jdbcTemplate.query("select * from ntf_tx order by id desc limit 20", ROW_MAPPER);
    }
}
