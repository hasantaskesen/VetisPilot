package com.vetispilot.channel;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Database work for orders that arrive from a channel (US-05). */
@Repository
public class ChannelOrderRepository {

    public record Existing(long id, String status) { }

    public record Branch(long id, boolean open, long sellerId) { }

    /** A product of the branch's seller, with the branch stock and whether the branch closed it in this channel. */
    /** {@code price} = the price the customer pays now in this channel (after a running discount, US-14). */
    /** {@code expired} = the branch's best-before date has passed (Berlin date): never sold. */
    public record Product(long id, String sku, BigDecimal price, BigDecimal volumeL, int stock, boolean closedInChannel,
                          Long discountId, boolean expired) {
        public Product(long id, String sku, BigDecimal price, BigDecimal volumeL, int stock, boolean closedInChannel) {
            this(id, sku, price, volumeL, stock, closedInChannel, null, false);
        }
    }

    private final NamedParameterJdbcTemplate jdbc;

    public ChannelOrderRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Short> channelId(String code) {
        return jdbc.queryForList("SELECT id FROM channels WHERE code = :c AND active", Map.of("c", code), Short.class)
                .stream().findFirst();
    }

    /** Is this channel order number already known? (idempotency, E2) */
    public Optional<Existing> find(short channelId, String orderNo) {
        return jdbc.query("""
                SELECT id, status FROM orders
                 WHERE channel_id = :ch AND external_order_no = :no AND COALESCE(split_part, 1) = 1
                """, Map.of("ch", channelId, "no", orderNo),
                (rs, i) -> new Existing(rs.getLong("id"), rs.getString("status"))).stream().findFirst();
    }

    public Optional<Branch> branch(long branchId) {
        return jdbc.query("SELECT id, is_open, seller_id FROM branches WHERE id = :id AND active", Map.of("id", branchId),
                (rs, i) -> new Branch(rs.getLong("id"), rs.getBoolean("is_open"), rs.getLong("seller_id")))
                .stream().findFirst();
    }

    public List<Product> products(long branchId, long sellerId, short channelId, List<String> skus) {
        return jdbc.query("""
                SELECT p.id, p.sku, p.price, p.volume_l, COALESCE(bs.quantity, 0) AS stock,
                       COALESCE(NOT s.on_sale, FALSE) AS closed, d.id AS discount_id,
                       COALESCE(bs.best_before < (now() AT TIME ZONE 'Europe/Berlin')::date, FALSE) AS expired,
                       CASE WHEN d.id IS NULL THEN p.price
                            ELSE GREATEST(0.01, ROUND(GREATEST(CASE d.type WHEN 'PERCENT' THEN p.price * (1 - LEAST(d.value, 70) / 100)
                                                                         ELSE p.price - d.value END, p.price * 0.30), 2)) END AS pay_price
                  FROM products p
                  LEFT JOIN branch_stock bs ON bs.branch_id = :branch AND bs.product_id = p.id
                  LEFT JOIN product_channel_status s ON s.branch_id = :branch AND s.product_id = p.id AND s.channel_id = :ch
                  -- a running discount of this branch and channel (at most one per product, PD-18 / V8)
                  LEFT JOIN LATERAL (SELECT dd.id, dd.type, dd.value FROM discount_products dp JOIN discounts dd ON dd.id = dp.discount_id
                                      WHERE dp.product_id = p.id AND dd.branch_id = :branch AND dd.channel_id = :ch
                                        AND dd.stopped_at IS NULL AND dd.starts_at <= now() AND dd.ends_at > now()
                                      ORDER BY dd.id LIMIT 1) d ON TRUE
                 WHERE p.seller_id = :seller AND p.status = 'ACTIVE' AND p.sku IN (:skus)
                """, new MapSqlParameterSource().addValue("branch", branchId).addValue("seller", sellerId)
                .addValue("ch", channelId).addValue("skus", skus),
                (rs, i) -> new Product(rs.getLong("id"), rs.getString("sku"), rs.getBigDecimal("pay_price"),
                        rs.getBigDecimal("volume_l"), rs.getInt("stock"), rs.getBoolean("closed"),
                        rs.getObject("discount_id") == null ? null : rs.getLong("discount_id"), rs.getBoolean("expired")));
    }

    /**
     * @param splitPart null for a normal order; 1, 2, 3 … for the parts of a split order
     * @param parentId  null for a normal order and for part 1; the id of part 1 for the other parts
     */
    public long insertOrder(short channelId, String orderNo, long branchId, BigDecimal total, String note,
                            Integer splitPart, Long parentId) {
        return jdbc.queryForObject("""
                INSERT INTO orders (channel_id, external_order_no, branch_id, status, total_amount, customer_note,
                                    split_part, split_parent_id)
                VALUES (:ch, :no, :branch, 'PENDING', :total, :note, :part, :parent)
                RETURNING id
                """, new MapSqlParameterSource().addValue("ch", channelId).addValue("no", orderNo)
                .addValue("branch", branchId).addValue("total", total).addValue("note", note)
                .addValue("part", splitPart).addValue("parent", parentId), Long.class);
    }

    /** How many rows (parts) an order number has – 1 for an order that was not split. */
    public int partCount(short channelId, String orderNo) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM orders WHERE channel_id = :ch AND external_order_no = :no",
                Map.of("ch", channelId, "no", orderNo), Integer.class);
        return n == null ? 0 : n;
    }

    /** {@code discountId} = the discount that gave the price, null for the list price. */
    public void insertItem(long orderId, long productId, int quantity, BigDecimal unitPrice, Long discountId) {
        jdbc.update("""
                INSERT INTO order_items (order_id, product_id, quantity, unit_price, discount_id)
                VALUES (:o, :p, :q, :price, :discount)
                """, new MapSqlParameterSource().addValue("o", orderId).addValue("p", productId).addValue("q", quantity)
                .addValue("price", unitPrice).addValue("discount", discountId));
    }

    public void addReceivedHistory(long orderId) {
        jdbc.update("""
                INSERT INTO order_status_history (order_id, from_status, to_status, source)
                VALUES (:o, NULL, 'PENDING', 'CHANNEL')
                """, Map.of("o", orderId));
    }

    // ---------- status messages from the channel (US-11, US-12) ----------

    /** One row of a channel order: the order itself, or one part of a split order. */
    public record Row(long id, Integer splitPart, String status) { }

    public List<Row> rows(short channelId, String orderNo) {
        return jdbc.query("""
                SELECT id, split_part, status FROM orders
                 WHERE channel_id = :ch AND external_order_no = :no
                 ORDER BY COALESCE(split_part, 1)
                """, Map.of("ch", channelId, "no", orderNo),
                (rs, i) -> new Row(rs.getLong("id"), rs.getObject("split_part", Integer.class), rs.getString("status")));
    }

    /** READY → ON_THE_WAY or ON_THE_WAY → DELIVERED, only if the row still has the expected status. */
    public int moveStatus(long id, String from, String to) {
        return jdbc.update("UPDATE orders SET status = :to, updated_at = now() WHERE id = :id AND status = :from",
                Map.of("id", id, "from", from, "to", to));
    }

    /** The customer cancelled in the channel app (or the address is wrong); the trigger sets affects_store_score = false. */
    public int cancelByChannel(long id, String reason) {
        return jdbc.update("""
                UPDATE orders SET status = 'CANCELLED', cancelled_by = 'CHANNEL', cancel_reason = :reason, updated_at = now()
                 WHERE id = :id AND status IN ('PENDING', 'PICKING')
                """, Map.of("id", id, "reason", reason));
    }

    public void addChannelHistory(long orderId, String from, String to, String note) {
        jdbc.update("""
                INSERT INTO order_status_history (order_id, from_status, to_status, source, note)
                VALUES (:o, :from, :to, 'CHANNEL', :note)
                """, new MapSqlParameterSource().addValue("o", orderId).addValue("from", from).addValue("to", to)
                .addValue("note", note));
    }
}
