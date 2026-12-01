package com.vetispilot.report;

import com.vetispilot.common.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sales report per day, week, month and year (US-52, PD-15) and the numbers of the home page.
 *
 * <p>Definitions (the same in the panel, the docs and here):</p>
 * <ul>
 *   <li><b>orders</b> – customer orders received in the period; a split order counts <b>once</b> (part 1)</li>
 *   <li><b>cancelled</b> – of these, the cancelled ones</li>
 *   <li><b>revenue</b> – value of the orders that were not cancelled: the final amount once ready, before that the ordered amount</li>
 *   <li><b>refunds</b> – money given back for returns in the period; <b>net revenue</b> = revenue − refunds</li>
 *   <li><b>average basket</b> = revenue ÷ (orders − cancelled)</li>
 * </ul>
 * Days follow Berlin time; the day view shows the opening hours 08 – 21 (earlier / later orders join the first / last hour).
 */
@Service
public class ReportService {

    public static final List<String> PERIODS = List.of("DAY", "WEEK", "MONTH", "YEAR");
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    public record Bucket(String key, int orders, BigDecimal revenue, int cancelled, int returns) { }

    public record Totals(int orders, BigDecimal revenue, int cancelled, int returns, BigDecimal refunds,
                         BigDecimal netRevenue, BigDecimal avgBasket) { }

    public record TopProduct(String sku, Map<String, String> name, String brand, int quantity) { }

    public record Report(String channel, String period, LocalDate from, LocalDate to, Totals totals,
                         List<Bucket> buckets, List<TopProduct> topProducts) { }

    /** Home page: per channel what is open right now and today's numbers. */
    public record ChannelToday(String channel, int activeOrders, int pendingReturns, Totals today) { }

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    public ReportService(NamedParameterJdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public Report report(long branchId, String channelIn, String periodIn) {
        String channel = channelIn == null ? "" : channelIn.trim().toUpperCase(Locale.ROOT);
        String period = periodIn == null || periodIn.isBlank() ? "DAY" : periodIn.trim().toUpperCase(Locale.ROOT);
        if (!PERIODS.contains(period)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_PERIOD", "Periods: " + PERIODS);
        }
        LocalDate today = LocalDate.now(clock.withZone(BERLIN));
        LocalDate from = switch (period) {
            case "WEEK" -> today.minusDays(6);
            case "MONTH" -> today.withDayOfMonth(1);
            case "YEAR" -> today.withDayOfYear(1);
            default -> today;
        };
        List<String> keys = new ArrayList<>();
        switch (period) {
            case "DAY" -> { for (int h = 8; h <= 21; h++) keys.add(String.valueOf(h)); }
            case "YEAR" -> { for (int m = 1; m <= today.getMonthValue(); m++) keys.add(String.valueOf(m)); }
            default -> { for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) keys.add(d.toString()); }
        }
        String bucket = switch (period) {
            case "DAY" -> "LEAST(21, GREATEST(8, extract(hour FROM %s)::int))::text";
            case "YEAR" -> "extract(month FROM %s)::int::text";
            default -> "to_char(%s, 'YYYY-MM-DD')";
        };
        var p = new MapSqlParameterSource().addValue("branch", branchId).addValue("channel", channel)
                .addValue("from", Timestamp.from(from.atStartOfDay(BERLIN).toInstant()))
                .addValue("to", Timestamp.from(today.plusDays(1).atStartOfDay(BERLIN).toInstant()));

        Map<String, Object[]> perKey = new HashMap<>();   // key -> {orders, revenue, cancelled, returns}
        jdbc.query("SELECT " + bucket.formatted("(o.received_at AT TIME ZONE 'Europe/Berlin')") + """
                        AS k,
                       count(*) FILTER (WHERE o.split_parent_id IS NULL) AS orders,
                       count(*) FILTER (WHERE o.split_parent_id IS NULL AND o.status = 'CANCELLED') AS cancelled,
                       COALESCE(sum(COALESCE(o.final_amount, o.total_amount)) FILTER (WHERE o.status <> 'CANCELLED'), 0) AS revenue
                  FROM orders o JOIN channels ch ON ch.id = o.channel_id
                 WHERE o.branch_id = :branch AND ch.code = :channel AND o.received_at >= :from AND o.received_at < :to
                 GROUP BY 1
                """, p, rs -> {
            perKey.put(rs.getString("k"), new Object[] {rs.getInt("orders"), rs.getBigDecimal("revenue"), rs.getInt("cancelled"), 0});
        });
        jdbc.query("SELECT " + bucket.formatted("(r.requested_at AT TIME ZONE 'Europe/Berlin')") + """
                        AS k, count(*) AS n
                  FROM returns r JOIN orders o ON o.id = r.order_id JOIN channels ch ON ch.id = o.channel_id
                 WHERE o.branch_id = :branch AND ch.code = :channel AND r.requested_at >= :from AND r.requested_at < :to
                 GROUP BY 1
                """, p, rs -> {
            perKey.computeIfAbsent(rs.getString("k"), k -> new Object[] {0, BigDecimal.ZERO, 0, 0})[3] = rs.getInt("n");
        });

        List<Bucket> buckets = new ArrayList<>();
        int orders = 0;
        int cancelled = 0;
        int returns = 0;
        BigDecimal revenue = BigDecimal.ZERO;
        for (String k : keys) {
            Object[] v = perKey.getOrDefault(k, new Object[] {0, BigDecimal.ZERO, 0, 0});
            buckets.add(new Bucket(k, (int) v[0], (BigDecimal) v[1], (int) v[2], (int) v[3]));
            orders += (int) v[0];
            revenue = revenue.add((BigDecimal) v[1]);
            cancelled += (int) v[2];
            returns += (int) v[3];
        }
        BigDecimal refunds = jdbc.queryForObject("""
                SELECT COALESCE(sum(r.refund_amount), 0)
                  FROM returns r JOIN orders o ON o.id = r.order_id JOIN channels ch ON ch.id = o.channel_id
                 WHERE o.branch_id = :branch AND ch.code = :channel AND r.refunded_at >= :from AND r.refunded_at < :to
                """, p, BigDecimal.class);
        Totals totals = totals(orders, revenue, cancelled, returns, refunds);

        List<TopProduct> top = jdbc.query("""
                SELECT p.sku, p.name_en, p.name_de, p.name_tr, b.name AS brand, sum(i.quantity) AS qty
                  FROM orders o
                  JOIN channels ch   ON ch.id = o.channel_id
                  JOIN order_items i ON i.order_id = o.id
                  JOIN products p    ON p.id = i.product_id
                  JOIN brands b      ON b.id = p.brand_id
                 WHERE o.branch_id = :branch AND ch.code = :channel AND o.status <> 'CANCELLED'
                   AND o.received_at >= :from AND o.received_at < :to
                 GROUP BY p.sku, p.name_en, p.name_de, p.name_tr, b.name
                 ORDER BY qty DESC, p.sku LIMIT 5
                """, p, (rs, i) -> new TopProduct(rs.getString("sku"),
                Map.of("en", rs.getString("name_en"), "de", rs.getString("name_de"), "tr", rs.getString("name_tr")),
                rs.getString("brand"), rs.getInt("qty")));
        return new Report(channel, period, from, today, totals, buckets, top);
    }

    @Transactional(readOnly = true)
    public List<ChannelToday> home(long branchId) {
        List<String> channels = jdbc.queryForList("SELECT code FROM channels WHERE active ORDER BY id", Map.of(), String.class);
        List<ChannelToday> out = new ArrayList<>();
        for (String ch : channels) {
            var p = Map.of("branch", branchId, "channel", ch);
            Integer active = jdbc.queryForObject("""
                    SELECT count(*) FROM orders o JOIN channels c ON c.id = o.channel_id
                     WHERE o.branch_id = :branch AND c.code = :channel AND o.status IN ('PENDING', 'PICKING', 'READY')
                    """, p, Integer.class);
            Integer pending = jdbc.queryForObject("""
                    SELECT count(*) FROM returns r JOIN orders o ON o.id = r.order_id JOIN channels c ON c.id = o.channel_id
                     WHERE o.branch_id = :branch AND c.code = :channel AND r.status = 'REQUESTED'
                    """, p, Integer.class);
            out.add(new ChannelToday(ch, active == null ? 0 : active, pending == null ? 0 : pending,
                    report(branchId, ch, "DAY").totals()));
        }
        return out;
    }

    static Totals totals(int orders, BigDecimal revenue, int cancelled, int returns, BigDecimal refunds) {
        int live = orders - cancelled;
        BigDecimal avg = live > 0 ? revenue.divide(BigDecimal.valueOf(live), 2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        return new Totals(orders, revenue, cancelled, returns, refunds, revenue.subtract(refunds), avg);
    }
}
