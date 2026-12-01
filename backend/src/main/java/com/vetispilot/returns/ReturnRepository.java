package com.vetispilot.returns;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Returns, their lines and the handover with the courier – plain SQL, always limited to one branch. */
@Repository
public class ReturnRepository {

    public record Head(long id, String returnNo, long orderId, String orderNo, String channel, String status,
                       String reasonCode, String customerReason, BigDecimal refund, Instant requestedAt, Instant decidedAt,
                       String decidedBy, String rejectionReason, Instant refundedAt) { }

    public record Handover(long id, String status, String courierName, Instant qrCreatedAt, Instant receivedAt,
                           Instant rejectedAt, String rejectionReason) { }

    private static final String HEAD = """
            SELECT r.id, r.external_return_no, r.order_id, o.external_order_no, ch.code AS channel, r.status, r.reason_code,
                   r.customer_reason, r.refund_amount, r.requested_at, r.decided_at, u.full_name AS decided_by,
                   r.rejection_reason, r.refunded_at
              FROM returns r
              JOIN orders o    ON o.id = r.order_id
              JOIN channels ch ON ch.id = o.channel_id
              LEFT JOIN users u ON u.id = r.decided_by
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public ReturnRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Head> list(long branchId, String channel, String status) {
        return jdbc.query(HEAD + """
                 WHERE o.branch_id = :branch
                   AND (CAST(:channel AS VARCHAR) IS NULL OR ch.code = :channel)
                   AND (CAST(:status AS VARCHAR) IS NULL OR r.status = :status)
                 ORDER BY CASE WHEN r.status = 'REQUESTED' THEN 0 ELSE 1 END, r.requested_at DESC
                """, new MapSqlParameterSource().addValue("branch", branchId).addValue("channel", channel).addValue("status", status),
                (rs, i) -> head(rs));
    }

    public Optional<Head> head(long branchId, long returnId) {
        return jdbc.query(HEAD + " WHERE r.id = :id AND o.branch_id = :branch", Map.of("id", returnId, "branch", branchId),
                (rs, i) -> head(rs)).stream().findFirst();
    }

    /** For the courier and the channel, who have no branch login. */
    public Optional<Head> headAnyBranch(long returnId) {
        return jdbc.query(HEAD + " WHERE r.id = :id", Map.of("id", returnId), (rs, i) -> head(rs)).stream().findFirst();
    }

    public List<ReturnViews.Line> lines(long returnId) {
        return jdbc.query("""
                SELECT p.sku, p.name_en, p.name_de, p.name_tr, p.size_en, p.size_de, p.size_tr, ri.quantity, oi.unit_price
                  FROM return_items ri
                  JOIN order_items oi ON oi.id = ri.order_item_id
                  JOIN products p     ON p.id = oi.product_id
                 WHERE ri.return_id = :r ORDER BY ri.id
                """, Map.of("r", returnId), (rs, i) -> new ReturnViews.Line(rs.getString("sku"),
                Map.of("en", rs.getString("name_en"), "de", rs.getString("name_de"), "tr", rs.getString("name_tr")),
                Map.of("en", rs.getString("size_en"), "de", rs.getString("size_de"), "tr", rs.getString("size_tr")),
                rs.getInt("quantity"), rs.getBigDecimal("unit_price"),
                rs.getBigDecimal("unit_price").multiply(BigDecimal.valueOf(rs.getInt("quantity")))));
    }

    public Optional<Handover> handover(long returnId) {
        return jdbc.query("""
                SELECT id, status, courier_name, qr_created_at, received_at, rejected_at, rejection_reason
                  FROM return_handovers WHERE return_id = :r
                """, Map.of("r", returnId), (rs, i) -> new Handover(rs.getLong("id"), rs.getString("status"),
                rs.getString("courier_name"), instant(rs, "qr_created_at"), instant(rs, "received_at"),
                instant(rs, "rejected_at"), rs.getString("rejection_reason"))).stream().findFirst();
    }

    // ---------- decisions of the branch (US-19) ----------

    public int approve(long returnId, long userId) {
        return jdbc.update("""
                UPDATE returns SET status = 'APPROVED', decided_at = now(), decided_by = :u
                 WHERE id = :r AND status = 'REQUESTED'
                """, Map.of("r", returnId, "u", userId));
    }

    public int reject(long returnId, long userId, String reason) {
        return jdbc.update("""
                UPDATE returns SET status = 'REJECTED', decided_at = now(), decided_by = :u, rejection_reason = :why
                 WHERE id = :r AND status = 'REQUESTED'
                """, Map.of("r", returnId, "u", userId, "why", reason));
    }

    public void createHandover(long returnId) {
        jdbc.update("INSERT INTO return_handovers (return_id, status) VALUES (:r, 'ASSIGNING')", Map.of("r", returnId));
    }

    // ---------- handover with the courier (US-48, US-49) ----------

    /** The status trigger of V2 refuses every step that is not ASSIGNING → ON_WAY → AT_STORE → QR_CREATED → RECEIVED. */
    public int courierStep(long returnId, String from, String to, String courierName) {
        return jdbc.update("""
                UPDATE return_handovers SET status = :to, courier_name = COALESCE(:courier, courier_name)
                 WHERE return_id = :r AND status = :from
                """, new MapSqlParameterSource().addValue("r", returnId).addValue("from", from).addValue("to", to)
                .addValue("courier", courierName));
    }

    public int createQr(long returnId, String tokenHash, long userId) {
        return jdbc.update("""
                UPDATE return_handovers SET status = 'QR_CREATED', token_hash = :hash, qr_created_at = now(), qr_created_by = :u
                 WHERE return_id = :r AND status = 'AT_STORE'
                """, Map.of("r", returnId, "hash", tokenHash, "u", userId));
    }

    public int refuseHandover(long returnId, long userId, String reason) {
        return jdbc.update("""
                UPDATE return_handovers SET status = 'REJECTED', rejected_at = now(), rejected_by = :u, rejection_reason = :why
                 WHERE return_id = :r AND status = 'AT_STORE'
                """, Map.of("r", returnId, "u", userId, "why", reason));
    }

    /** The courier scanned the code: the one-time code is used up at the same moment (token_hash stays as proof). */
    public Optional<Long> receiveByToken(String tokenHash) {
        return jdbc.queryForList("""
                UPDATE return_handovers SET status = 'RECEIVED', received_at = now()
                 WHERE token_hash = :hash AND status = 'QR_CREATED'
                RETURNING return_id
                """, Map.of("hash", tokenHash), Long.class).stream().findFirst();
    }

    public Optional<Long> returnByValidToken(String tokenHash) {
        return jdbc.queryForList("SELECT return_id FROM return_handovers WHERE token_hash = :hash AND status = 'QR_CREATED'",
                Map.of("hash", tokenHash), Long.class).stream().findFirst();
    }

    public void markRefunded(long returnId) {
        jdbc.update("UPDATE returns SET refunded_at = now() WHERE id = :r AND refunded_at IS NULL", Map.of("r", returnId));
    }

    // ---------- requests from the channel (US-18) ----------

    public record OrderRow(long id, long branchId, String status) { }

    public Optional<OrderRow> deliveredPart(short channelId, String orderNo, int part) {
        return jdbc.query("""
                SELECT id, branch_id, status FROM orders
                 WHERE channel_id = :ch AND external_order_no = :no AND COALESCE(split_part, 1) = :part
                """, Map.of("ch", channelId, "no", orderNo, "part", part),
                (rs, i) -> new OrderRow(rs.getLong("id"), rs.getLong("branch_id"), rs.getString("status"))).stream().findFirst();
    }

    /** An order line with how much of it was delivered and how much is already in other returns. */
    public record ReturnableLine(long itemId, String sku, int delivered, int alreadyReturned, BigDecimal unitPrice) { }

    public List<ReturnableLine> returnableLines(long orderId) {
        return jdbc.query("""
                SELECT oi.id, p.sku, COALESCE(oi.picked_quantity, oi.quantity) AS delivered, oi.unit_price,
                       COALESCE((SELECT sum(ri.quantity) FROM return_items ri JOIN returns r ON r.id = ri.return_id
                                  WHERE ri.order_item_id = oi.id AND r.status <> 'REJECTED'), 0) AS returned
                  FROM order_items oi JOIN products p ON p.id = oi.product_id
                 WHERE oi.order_id = :o
                """, Map.of("o", orderId), (rs, i) -> new ReturnableLine(rs.getLong("id"), rs.getString("sku"),
                rs.getInt("delivered"), rs.getInt("returned"), rs.getBigDecimal("unit_price")));
    }

    public Optional<Long> findByNo(long orderId, String returnNo) {
        return jdbc.queryForList("SELECT id FROM returns WHERE order_id = :o AND external_return_no = :no",
                Map.of("o", orderId, "no", returnNo), Long.class).stream().findFirst();
    }

    public Optional<Long> findByChannelNo(short channelId, String returnNo) {
        return jdbc.queryForList("""
                SELECT r.id FROM returns r JOIN orders o ON o.id = r.order_id
                 WHERE o.channel_id = :ch AND r.external_return_no = :no
                """, Map.of("ch", channelId, "no", returnNo), Long.class).stream().findFirst();
    }

    public long insertReturn(long orderId, String returnNo, String reasonCode, String customerReason, BigDecimal refund) {
        return jdbc.queryForObject("""
                INSERT INTO returns (order_id, external_return_no, status, customer_reason, refund_amount, reason_code)
                VALUES (:o, :no, 'REQUESTED', :why, :refund, :code) RETURNING id
                """, new MapSqlParameterSource().addValue("o", orderId).addValue("no", returnNo).addValue("why", customerReason)
                .addValue("refund", refund).addValue("code", reasonCode), Long.class);
    }

    public void insertLine(long returnId, long orderItemId, int quantity) {
        jdbc.update("INSERT INTO return_items (return_id, order_item_id, quantity) VALUES (:r, :i, :q)",
                Map.of("r", returnId, "i", orderItemId, "q", quantity));
    }

    private static Head head(ResultSet rs) throws SQLException {
        return new Head(rs.getLong("id"), rs.getString("external_return_no"), rs.getLong("order_id"),
                rs.getString("external_order_no"), rs.getString("channel"), rs.getString("status"), rs.getString("reason_code"),
                rs.getString("customer_reason"), rs.getBigDecimal("refund_amount"), instant(rs, "requested_at"),
                instant(rs, "decided_at"), rs.getString("decided_by"), rs.getString("rejection_reason"), instant(rs, "refunded_at"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp ts = rs.getTimestamp(column);
        return ts == null ? null : ts.toInstant();
    }
}
