package com.vetispilot.discount;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/** Plain SQL for the discounts of a branch (PD-18, US-54). */
@Repository
public class DiscountRepository {

    /** A product that could join a discount. */
    public record Candidate(long id, String sku) { }

    /** One discount as the panel shows it; {@code skus} = the products it was started for. */
    public record View(long id, String channel, String scope, String category, String type, BigDecimal value,
                       Instant startsAt, Instant endsAt, Instant stoppedAt, boolean running, String createdBy,
                       List<String> skus) { }

    private final NamedParameterJdbcTemplate jdbc;

    public DiscountRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Short> channelId(String code) {
        return jdbc.query("SELECT id FROM channels WHERE code = :c AND active", Map.of("c", code),
                (rs, i) -> rs.getShort("id")).stream().findFirst();
    }

    public Optional<Short> categoryId(String code) {
        return jdbc.query("SELECT id FROM categories WHERE code = :c", Map.of("c", code),
                (rs, i) -> rs.getShort("id")).stream().findFirst();
    }

    public long sellerOf(long branchId) {
        return jdbc.queryForObject("SELECT seller_id FROM branches WHERE id = :b", Map.of("b", branchId), Long.class);
    }

    /** Two people starting a discount in the same branch and channel wait for each other (until the transaction ends). */
    public void lock(long branchId, short channelId) {
        jdbc.query("SELECT pg_advisory_xact_lock(:b, :c)", Map.of("b", (int) branchId, "c", (int) channelId), rs -> { });
    }

    /**
     * Products in stock that match the choice: ALL, CATEGORY, PRODUCTS (the given SKUs) or BEST_BEFORE
     * (best-before date 0 – 3 days away; with SKUs only the ticked ones).
     */
    public List<Candidate> candidates(long branchId, long sellerId, String scope, Short categoryId, List<String> skus,
                                      LocalDate today) {
        String filter = switch (scope) {
            case "CATEGORY" -> " AND p.category_id = :cat";
            case "PRODUCTS" -> " AND p.sku IN (:skus)";
            case "BEST_BEFORE" -> " AND bs.best_before BETWEEN :today AND :today + 3"
                    + (skus == null || skus.isEmpty() ? "" : " AND p.sku IN (:skus)");
            default -> "";
        };
        return jdbc.query("""
                SELECT p.id, p.sku
                  FROM products p
                  JOIN branch_stock bs ON bs.branch_id = :branch AND bs.product_id = p.id
                 WHERE p.seller_id = :seller AND p.status = 'ACTIVE' AND bs.quantity > 0
                   AND (bs.best_before IS NULL OR bs.best_before >= :today)   -- past the best-before date = never sold
                """ + filter + " ORDER BY p.sku",
                new MapSqlParameterSource().addValue("branch", branchId).addValue("seller", sellerId)
                        .addValue("cat", categoryId).addValue("skus", skus == null || skus.isEmpty() ? List.of("") : skus)
                        .addValue("today", today),
                (rs, i) -> new Candidate(rs.getLong("id"), rs.getString("sku")));
    }

    /** Of the given products, those already in a running discount of this branch and channel. */
    public Set<Long> busy(long branchId, short channelId, List<Long> productIds) {
        return new HashSet<>(jdbc.queryForList("""
                SELECT DISTINCT dp.product_id
                  FROM discount_products dp JOIN discounts d ON d.id = dp.discount_id
                 WHERE d.branch_id = :b AND d.channel_id = :c AND d.stopped_at IS NULL AND d.ends_at > now()
                   AND dp.product_id IN (:ids)
                """, new MapSqlParameterSource().addValue("b", branchId).addValue("c", channelId).addValue("ids", productIds),
                Long.class));
    }

    public long insert(long branchId, short channelId, String scope, Short categoryId, String type, BigDecimal value,
                       Instant endsAt, long userId) {
        return jdbc.queryForObject("""
                INSERT INTO discounts (branch_id, channel_id, scope, category_id, type, value, ends_at, created_by)
                VALUES (:b, :c, :scope, :cat, :type, :value, :ends, :user)
                RETURNING id
                """, new MapSqlParameterSource().addValue("b", branchId).addValue("c", channelId).addValue("scope", scope)
                .addValue("cat", categoryId).addValue("type", type).addValue("value", value)
                .addValue("ends", Timestamp.from(endsAt)).addValue("user", userId), Long.class);
    }

    public void insertProduct(long discountId, long productId) {
        jdbc.update("INSERT INTO discount_products (discount_id, product_id) VALUES (:d, :p)",
                Map.of("d", discountId, "p", productId));
    }

    /** Running discounts first (ending soonest first), then the 10 that ended last. */
    public List<View> list(long branchId, String channel) {
        return query(" AND ch.code = :channel", new MapSqlParameterSource().addValue("b", branchId).addValue("channel", channel));
    }

    public Optional<View> find(long branchId, long id) {
        return query(" AND d.id = :id", new MapSqlParameterSource().addValue("b", branchId).addValue("id", id))
                .stream().findFirst();
    }

    /** @return 1 when the discount was running and is stopped now, 0 otherwise */
    public int stop(long branchId, long id) {
        return jdbc.update("""
                UPDATE discounts SET stopped_at = now()
                 WHERE id = :id AND branch_id = :b AND stopped_at IS NULL AND ends_at > now()
                """, Map.of("id", id, "b", branchId));
    }

    private List<View> query(String where, MapSqlParameterSource p) {
        List<View> all = jdbc.query("""
                SELECT d.id, ch.code AS channel, d.scope, c.code AS category, d.type, d.value, d.starts_at, d.ends_at,
                       d.stopped_at, (d.stopped_at IS NULL AND d.ends_at > now()) AS running, u.full_name AS created_by,
                       ARRAY(SELECT p.sku FROM discount_products dp JOIN products p ON p.id = dp.product_id
                              WHERE dp.discount_id = d.id ORDER BY p.sku) AS skus
                  FROM discounts d
                  JOIN channels ch ON ch.id = d.channel_id
                  JOIN users u ON u.id = d.created_by
                  LEFT JOIN categories c ON c.id = d.category_id
                 WHERE d.branch_id = :b""" + where + """

                 ORDER BY running DESC,
                          CASE WHEN d.stopped_at IS NULL AND d.ends_at > now() THEN d.ends_at END ASC,
                          COALESCE(d.stopped_at, d.ends_at) DESC
                """, p, (rs, i) -> new View(rs.getLong("id"), rs.getString("channel"), rs.getString("scope"),
                rs.getString("category"), rs.getString("type"), rs.getBigDecimal("value"),
                rs.getTimestamp("starts_at").toInstant(), rs.getTimestamp("ends_at").toInstant(),
                rs.getTimestamp("stopped_at") == null ? null : rs.getTimestamp("stopped_at").toInstant(),
                rs.getBoolean("running"), rs.getString("created_by"),
                List.of((String[]) rs.getArray("skus").getArray())));
        long ended = 0;
        List<View> out = new java.util.ArrayList<>();
        for (View v : all) {
            if (v.running() || ended++ < 10) {
                out.add(v);
            }
        }
        return out;
    }
}
