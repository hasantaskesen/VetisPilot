package com.vetispilot.order;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Orders with plain SQL. Every query is limited to one branch – the one from the login token. */
@Repository
public class OrderRepository {

    /** A list row as it comes from the database. */
    public record Row(long id, String orderNo, Integer splitPart, String channel, String status,
                      Instant receivedAt, int itemCount, BigDecimal total) { }

    public record Head(long id, String orderNo, Integer splitPart, String channel, String status, Instant receivedAt,
                       String customerNote, BigDecimal total, BigDecimal finalAmount, Integer bagCount,
                       String cancelReason) { }

    private static final String LIST_SQL = """
            SELECT o.id, o.external_order_no, o.split_part, ch.code AS channel, o.status, o.received_at, o.total_amount,
                   COALESCE((SELECT sum(i.quantity) FROM order_items i WHERE i.order_id = o.id), 0) AS item_count
              FROM orders o
              JOIN channels ch ON ch.id = o.channel_id
             WHERE o.branch_id = :branch
               AND (CAST(:channel AS VARCHAR) IS NULL OR ch.code = :channel)
               AND (CAST(:status AS VARCHAR) IS NULL OR o.status = :status)
             ORDER BY CASE WHEN o.status = 'PENDING' THEN o.received_at END ASC,   -- waiting: oldest first
                      o.received_at DESC                                           -- everything else: newest first
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public OrderRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @param status null = every status (tab "All") */
    public List<Row> list(long branchId, String channel, String status) {
        var p = new MapSqlParameterSource().addValue("branch", branchId).addValue("channel", channel).addValue("status", status);
        return jdbc.query(LIST_SQL, p, (rs, i) -> new Row(rs.getLong("id"), rs.getString("external_order_no"),
                rs.getObject("split_part", Integer.class), rs.getString("channel"), rs.getString("status"),
                instant(rs, "received_at"), rs.getInt("item_count"), rs.getBigDecimal("total_amount")));
    }

    /** status → number of orders, for the numbers on the tabs */
    public Map<String, Integer> countByStatus(long branchId, String channel) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        jdbc.query("""
                SELECT o.status, count(*) FROM orders o JOIN channels ch ON ch.id = o.channel_id
                 WHERE o.branch_id = :branch AND (CAST(:channel AS VARCHAR) IS NULL OR ch.code = :channel)
                 GROUP BY o.status
                """, new MapSqlParameterSource().addValue("branch", branchId).addValue("channel", channel),
                rs -> { counts.put(rs.getString(1), rs.getInt(2)); });
        return counts;
    }

    public Optional<Head> head(long branchId, long orderId) {
        return jdbc.query("""
                SELECT o.id, o.external_order_no, o.split_part, ch.code AS channel, o.status, o.received_at,
                       o.customer_note, o.total_amount, o.final_amount, o.bag_count, o.cancel_reason
                  FROM orders o JOIN channels ch ON ch.id = o.channel_id
                 WHERE o.id = :id AND o.branch_id = :branch
                """, Map.of("id", orderId, "branch", branchId),
                (rs, i) -> new Head(rs.getLong("id"), rs.getString("external_order_no"), rs.getObject("split_part", Integer.class),
                        rs.getString("channel"), rs.getString("status"), instant(rs, "received_at"),
                        rs.getString("customer_note"), rs.getBigDecimal("total_amount"), rs.getBigDecimal("final_amount"),
                        rs.getObject("bag_count", Integer.class), rs.getString("cancel_reason")))
                .stream().findFirst();
    }

    public List<OrderViews.Line> lines(long orderId) {
        return jdbc.query("""
                SELECT p.sku, p.name_en, p.name_de, p.name_tr, p.size_en, p.size_de, p.size_tr,
                       i.quantity, i.unit_price, i.line_status, i.picked_quantity, i.picked_weight_kg, i.final_amount
                  FROM order_items i JOIN products p ON p.id = i.product_id
                 WHERE i.order_id = :id
                 ORDER BY i.id
                """, Map.of("id", orderId), (rs, i) -> new OrderViews.Line(rs.getString("sku"),
                Map.of("en", rs.getString("name_en"), "de", rs.getString("name_de"), "tr", rs.getString("name_tr")),
                Map.of("en", rs.getString("size_en"), "de", rs.getString("size_de"), "tr", rs.getString("size_tr")),
                rs.getInt("quantity"), rs.getBigDecimal("unit_price"),
                rs.getBigDecimal("unit_price").multiply(BigDecimal.valueOf(rs.getInt("quantity"))),
                rs.getString("line_status"), rs.getObject("picked_quantity", Integer.class),
                rs.getBigDecimal("picked_weight_kg"), rs.getBigDecimal("final_amount")));
    }

    public List<OrderViews.HistoryEntry> history(long orderId) {
        return jdbc.query("""
                SELECT h.from_status, h.to_status, h.source, u.full_name, h.changed_at, h.note
                  FROM order_status_history h LEFT JOIN users u ON u.id = h.user_id
                 WHERE h.order_id = :id
                 ORDER BY h.changed_at, h.id
                """, Map.of("id", orderId), (rs, i) -> new OrderViews.HistoryEntry(rs.getString("from_status"),
                rs.getString("to_status"), rs.getString("source"), rs.getString("full_name"),
                instant(rs, "changed_at"), rs.getString("note")));
    }

    /**
     * PENDING → PICKING, but only if the order is still PENDING at this very moment.
     * Two employees clicking at the same time: the database lets exactly one of them win (returns 1 or 0).
     */
    public int startPicking(long branchId, long orderId) {
        return jdbc.update("""
                UPDATE orders SET status = 'PICKING', updated_at = now()
                 WHERE id = :id AND branch_id = :branch AND status = 'PENDING'
                """, Map.of("id", orderId, "branch", branchId));
    }

    public void addHistory(long orderId, String from, String to, long userId) {
        jdbc.update("""
                INSERT INTO order_status_history (order_id, from_status, to_status, source, user_id)
                VALUES (:id, :from, :to, 'USER', :user)
                """, Map.of("id", orderId, "from", from, "to", to, "user", userId));
    }

    // ---------- customer calls (US-35) ----------

    public void insertCall(long orderId, String purpose, String result, String answer, long userId, String note) {
        jdbc.update("""
                INSERT INTO customer_calls (order_id, purpose, result, customer_answer, called_by, note)
                VALUES (:o, :purpose, :result, :answer, :user, :note)
                """, new MapSqlParameterSource().addValue("o", orderId).addValue("purpose", purpose)
                .addValue("result", result).addValue("answer", answer).addValue("user", userId).addValue("note", note));
    }

    public int callCount(long orderId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM customer_calls WHERE order_id = :o", Map.of("o", orderId), Integer.class);
        return n == null ? 0 : n;
    }

    public List<OrderViews.Call> calls(long orderId) {
        return jdbc.query("""
                SELECT c.purpose, c.result, c.customer_answer, u.full_name, c.called_at, c.note
                  FROM customer_calls c JOIN users u ON u.id = c.called_by
                 WHERE c.order_id = :o ORDER BY c.called_at, c.id
                """, Map.of("o", orderId), (rs, i) -> new OrderViews.Call(rs.getString("purpose"), rs.getString("result"),
                rs.getString("customer_answer"), rs.getString("full_name"), instant(rs, "called_at"), rs.getString("note")));
    }

    // ---------- cancellation by the branch (US-12, PD-09) ----------

    /**
     * What the cancellation rules need to know about the calls of an order.
     * The spans are the time between the first and the last call (the 2 calls must be at least 2 minutes apart).
     * For a split order the calls of all its parts count – it is the same customer.
     */
    public record CallStats(int all, long spanAllSeconds, int noAnswer, long spanNoAnswerSeconds, boolean agreedToCancel) { }

    /** All rows of one customer order: the order itself, or every part of a split order (same channel number). */
    private static final String FAMILY = """
            SELECT f.id FROM orders f JOIN orders me ON me.id = :o
             WHERE f.channel_id = me.channel_id AND f.external_order_no = me.external_order_no AND f.branch_id = me.branch_id
            """;

    public CallStats callStats(long orderId) {
        return jdbc.queryForObject("""
                SELECT count(*) AS all_calls,
                       COALESCE(EXTRACT(EPOCH FROM max(called_at) - min(called_at)), 0) AS span_all,
                       count(*) FILTER (WHERE result = 'NO_ANSWER') AS no_answer,
                       COALESCE(EXTRACT(EPOCH FROM max(called_at) FILTER (WHERE result = 'NO_ANSWER')
                                              - min(called_at) FILTER (WHERE result = 'NO_ANSWER')), 0) AS span_no_answer,
                       COALESCE(bool_or(result = 'REACHED' AND customer_answer = 'AGREED_CANCELLATION'), FALSE) AS agreed
                  FROM customer_calls WHERE order_id IN (""" + FAMILY + ")",
                Map.of("o", orderId), (rs, i) -> new CallStats(rs.getInt("all_calls"), rs.getLong("span_all"),
                rs.getInt("no_answer"), rs.getLong("span_no_answer"), rs.getBoolean("agreed")));
    }

    /** One part of a split order (or the order itself if it was not split). */
    public record Part(long id, Integer splitPart, String status) { }

    public List<Part> parts(long orderId) {
        return jdbc.query("SELECT id, split_part, status FROM orders WHERE id IN (" + FAMILY + ") ORDER BY COALESCE(split_part, 1)",
                Map.of("o", orderId), (rs, i) -> new Part(rs.getLong("id"), rs.getObject("split_part", Integer.class),
                        rs.getString("status")));
    }

    /**
     * PENDING / PICKING → CANCELLED by the branch. The database trigger orders_cancel_guard checks the call rules
     * once more and sets affects_store_score. Returns 1, or 0 if the order is no longer open.
     */
    public int cancelByBranch(long branchId, long orderId, String reason) {
        return jdbc.update("""
                UPDATE orders SET status = 'CANCELLED', cancelled_by = 'BRANCH', cancel_reason = :reason, updated_at = now()
                 WHERE id = :id AND branch_id = :branch AND status IN ('PENDING', 'PICKING')
                """, Map.of("id", orderId, "branch", branchId, "reason", reason));
    }

    public Optional<Boolean> affectsStoreScore(long orderId) {
        return jdbc.queryForList("SELECT affects_store_score FROM orders WHERE id = :o", Map.of("o", orderId), Boolean.class)
                .stream().findFirst();
    }

    public void addHistory(long orderId, String from, String to, long userId, String note) {
        jdbc.update("""
                INSERT INTO order_status_history (order_id, from_status, to_status, source, user_id, note)
                VALUES (:id, :from, :to, 'USER', :user, :note)
                """, new MapSqlParameterSource().addValue("id", orderId).addValue("from", from).addValue("to", to)
                .addValue("user", userId).addValue("note", note));
    }

    // ---------- ready (US-10, US-44, US-45) ----------

    /** An order line with what the amount check needs. */
    public record PickLine(long itemId, String sku, int quantity, BigDecimal unitPrice, BigDecimal nominalKg) { }

    public List<PickLine> pickLines(long orderId) {
        return jdbc.query("""
                SELECT i.id, p.sku, i.quantity, i.unit_price, CASE WHEN p.sold_by = 'WEIGHT' THEN p.weight_kg END AS nominal_kg
                  FROM order_items i JOIN products p ON p.id = i.product_id
                 WHERE i.order_id = :o ORDER BY i.id
                """, Map.of("o", orderId), (rs, i) -> new PickLine(rs.getLong("id"), rs.getString("sku"), rs.getInt("quantity"),
                rs.getBigDecimal("unit_price"), rs.getBigDecimal("nominal_kg")));
    }

    public BigDecimal bagFee(long branchId) {
        return jdbc.queryForObject("SELECT bag_fee FROM branches WHERE id = :b", Map.of("b", branchId), BigDecimal.class);
    }

    public void saveLine(long itemId, String lineStatus, int picked, BigDecimal weightKg, String decision, BigDecimal finalAmount) {
        jdbc.update("""
                UPDATE order_items
                   SET line_status = :status, picked_quantity = :picked, picked_weight_kg = :kg,
                       customer_decision = :decision, final_amount = :amount
                 WHERE id = :id
                """, new MapSqlParameterSource().addValue("id", itemId).addValue("status", lineStatus).addValue("picked", picked)
                .addValue("kg", weightKg).addValue("decision", decision).addValue("amount", finalAmount));
    }

    /** PICKING → READY, only if the order is still PICKING (returns 1 or 0, like startPicking). */
    public int markReady(long branchId, long orderId, int bags, BigDecimal bagFee, BigDecimal finalAmount, Long customerOkBy) {
        return jdbc.update("""
                UPDATE orders
                   SET status = 'READY', bag_count = :bags, bag_fee = :fee, final_amount = :final,
                       customer_ok_at = CASE WHEN CAST(:okBy AS BIGINT) IS NULL THEN NULL ELSE now() END,
                       customer_ok_by = :okBy, updated_at = now()
                 WHERE id = :id AND branch_id = :branch AND status = 'PICKING'
                """, new MapSqlParameterSource().addValue("id", orderId).addValue("branch", branchId).addValue("bags", bags)
                .addValue("fee", bagFee).addValue("final", finalAmount).addValue("okBy", customerOkBy));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp ts = rs.getTimestamp(column);
        return ts == null ? null : ts.toInstant();
    }
}
