package com.vetispilot.product;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes products with plain SQL (like the exercises in pgAdmin).
 * For a list that joins five tables, SQL is easier to read than JPA entities.
 */
@Repository
public class ProductRepository {

    /** One product row before the channel status is added. */
    public record Row(long id, String sku, String barcode, String brand, String category,
                      String nameEn, String nameDe, String nameTr, String sizeEn, String sizeDe, String sizeTr,
                      BigDecimal price, String soldBy, BigDecimal weightKg, BigDecimal volumeL,
                      int stock, LocalDate bestBefore) { }

    private static final String LIST_SQL = """
            SELECT p.id, p.sku, p.barcode, b.name AS brand, c.code AS category,
                   p.name_en, p.name_de, p.name_tr, p.size_en, p.size_de, p.size_tr,
                   p.price, p.sold_by, p.weight_kg, p.volume_l,
                   COALESCE(bs.quantity, 0) AS stock, bs.best_before
              FROM products p
              JOIN brands b     ON b.id = p.brand_id
              JOIN categories c ON c.id = p.category_id
              JOIN branches br  ON br.id = :branch AND br.seller_id = p.seller_id   -- only the catalog of the branch's seller
              LEFT JOIN branch_stock bs ON bs.branch_id = br.id AND bs.product_id = p.id
             WHERE p.status = 'ACTIVE'
               AND (CAST(:category AS VARCHAR) IS NULL OR c.code = :category)
               AND (CAST(:q AS VARCHAR) IS NULL
                    OR lower(p.name_en || ' ' || p.name_de || ' ' || p.name_tr || ' ' || b.name || ' ' || p.sku
                             || ' ' || COALESCE(p.barcode, '')) LIKE lower(:q))
             ORDER BY c.sort_order, p.sku
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public ProductRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Row> list(long branchId, String q, String category) {
        var params = new MapSqlParameterSource()
                .addValue("branch", branchId)
                .addValue("category", category)
                // lower-case in the database, not in Java: on a Turkish computer Java turns "MILCH" into "mılch" (dotless ı)
                .addValue("q", q == null ? null : "%" + q + "%");
        return jdbc.query(LIST_SQL, params, (rs, i) -> {
            Date bb = rs.getDate("best_before");
            return new Row(rs.getLong("id"), rs.getString("sku"), rs.getString("barcode"), rs.getString("brand"),
                    rs.getString("category"), rs.getString("name_en"), rs.getString("name_de"), rs.getString("name_tr"),
                    rs.getString("size_en"), rs.getString("size_de"), rs.getString("size_tr"), rs.getBigDecimal("price"),
                    rs.getString("sold_by"), rs.getBigDecimal("weight_kg"), rs.getBigDecimal("volume_l"),
                    rs.getInt("stock"), bb == null ? null : bb.toLocalDate());
        });
    }

    /** Active channel codes in a fixed order, e.g. [HTGO, GK]. */
    public List<String> channelCodes() {
        return jdbc.queryForList("SELECT code FROM channels WHERE active ORDER BY id", Map.of(), String.class);
    }

    /** product id → channel codes in which the branch closed the sale */
    public Map<Long, Set<String>> closedChannels(long branchId) {
        Map<Long, Set<String>> closed = new HashMap<>();
        jdbc.query("""
                SELECT s.product_id, ch.code
                  FROM product_channel_status s JOIN channels ch ON ch.id = s.channel_id
                 WHERE s.branch_id = :branch AND NOT s.on_sale
                """, Map.of("branch", branchId),
                rs -> { closed.computeIfAbsent(rs.getLong(1), k -> new HashSet<>()).add(rs.getString(2)); });
        return closed;
    }

    public Optional<Row> findBySku(long branchId, String sku) {
        return list(branchId, null, null).stream().filter(r -> r.sku().equalsIgnoreCase(sku)).findFirst();
    }

    public Optional<Short> channelId(String code) {
        return jdbc.queryForList("SELECT id FROM channels WHERE code = :code AND active", Map.of("code", code), Short.class)
                .stream().findFirst();
    }

    /** Insert or update the sale status of one product in one channel of one branch. */
    public void saveSaleStatus(long branchId, long productId, short channelId, boolean onSale, long userId) {
        jdbc.update("""
                INSERT INTO product_channel_status (branch_id, product_id, channel_id, on_sale, updated_by, updated_at)
                VALUES (:branch, :product, :channel, :onSale, :user, now())
                ON CONFLICT (branch_id, product_id, channel_id)
                DO UPDATE SET on_sale = EXCLUDED.on_sale, updated_by = EXCLUDED.updated_by, updated_at = now()
                """, new MapSqlParameterSource()
                .addValue("branch", branchId).addValue("product", productId).addValue("channel", channelId)
                .addValue("onSale", onSale).addValue("user", userId));
    }
}
