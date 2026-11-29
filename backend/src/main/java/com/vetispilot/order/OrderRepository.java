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
                       i.quantity, i.unit_price, i.line_status
                  FROM order_items i JOIN products p ON p.id = i.product_id
                 WHERE i.order_id = :id
                 ORDER BY i.id
                """, Map.of("id", orderId), (rs, i) -> new OrderViews.Line(rs.getString("sku"),
                Map.of("en", rs.getString("name_en"), "de", rs.getString("name_de"), "tr", rs.getString("name_tr")),
                Map.of("en", rs.getString("size_en"), "de", rs.getString("size_de"), "tr", rs.getString("size_tr")),
                rs.getInt("quantity"), rs.getBigDecimal("unit_price"),
                rs.getBigDecimal("unit_price").multiply(BigDecimal.valueOf(rs.getInt("quantity"))),
                rs.getString("line_status")));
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

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp ts = rs.getTimestamp(column);
        return ts == null ? null : ts.toInstant();
    }
}
