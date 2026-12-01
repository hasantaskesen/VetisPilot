package com.vetispilot.review;

import com.vetispilot.common.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Customer ratings of a channel (US-51). Customers rate in the channel app after delivery: 1 – 5 stars for
 * service, taste and delivery; the panel only reads them.
 *
 * <p>The <b>overall</b> stars of one review = the average of its three criteria. The channel average is the
 * average of these; the star distribution counts each review under its rounded overall stars (4.33 → 4 ★).</p>
 */
@Service
public class ReviewService {

    public static final int LATEST = 20;

    public record Criteria(BigDecimal service, BigDecimal taste, BigDecimal delivery) { }

    /** {@code distribution} = number of reviews with 5, 4, 3, 2, 1 stars (in this order, like the panel). */
    public record Summary(String channel, int count, BigDecimal average, List<Integer> distribution, Criteria criteria,
                          List<Review> latest) { }

    public record Review(String orderNo, String customerName, int service, int taste, int delivery, BigDecimal overall,
                         String comment, Instant createdAt) { }

    private final NamedParameterJdbcTemplate jdbc;

    public ReviewService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Summary summary(long branchId, String channelIn) {
        String channel = channelIn == null ? "" : channelIn.trim().toUpperCase(Locale.ROOT);
        var p = Map.of("branch", branchId, "channel", channel);
        Integer known = jdbc.queryForObject("SELECT count(*) FROM channels WHERE code = :channel", p, Integer.class);
        if (known == null || known == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_CHANNEL", "Unknown channel: " + channel);
        }
        String from = """
                  FROM reviews r JOIN orders o ON o.id = r.order_id JOIN channels ch ON ch.id = o.channel_id
                 WHERE o.branch_id = :branch AND ch.code = :channel
                """;
        var totals = jdbc.queryForMap("""
                SELECT count(*) AS n,
                       avg((r.service + r.taste + r.delivery) / 3.0) AS overall,
                       avg(r.service) AS service, avg(r.taste) AS taste, avg(r.delivery) AS delivery,
                       count(*) FILTER (WHERE round((r.service + r.taste + r.delivery) / 3.0) = 5) AS s5,
                       count(*) FILTER (WHERE round((r.service + r.taste + r.delivery) / 3.0) = 4) AS s4,
                       count(*) FILTER (WHERE round((r.service + r.taste + r.delivery) / 3.0) = 3) AS s3,
                       count(*) FILTER (WHERE round((r.service + r.taste + r.delivery) / 3.0) = 2) AS s2,
                       count(*) FILTER (WHERE round((r.service + r.taste + r.delivery) / 3.0) = 1) AS s1
                """ + from, p);
        List<Review> latest = jdbc.query("""
                SELECT o.external_order_no, r.customer_name, r.service, r.taste, r.delivery, r.comment, r.created_at
                """ + from + " ORDER BY r.created_at DESC, r.id DESC LIMIT " + LATEST, p,
                (rs, i) -> new Review(rs.getString("external_order_no"), rs.getString("customer_name"), rs.getInt("service"),
                        rs.getInt("taste"), rs.getInt("delivery"),
                        overall(rs.getInt("service"), rs.getInt("taste"), rs.getInt("delivery")),
                        rs.getString("comment"), rs.getTimestamp("created_at").toInstant()));
        return new Summary(channel, ((Number) totals.get("n")).intValue(), one(totals.get("overall")),
                List.of(n(totals.get("s5")), n(totals.get("s4")), n(totals.get("s3")), n(totals.get("s2")), n(totals.get("s1"))),
                new Criteria(one(totals.get("service")), one(totals.get("taste")), one(totals.get("delivery"))), latest);
    }

    /** Overall stars of one review: the average of the three criteria, one decimal (5, 5, 4 → 4.7). */
    static BigDecimal overall(int service, int taste, int delivery) {
        return BigDecimal.valueOf(service + taste + delivery).divide(BigDecimal.valueOf(3), 1, RoundingMode.HALF_UP);
    }

    private static BigDecimal one(Object v) {
        return v == null ? BigDecimal.ZERO : new BigDecimal(v.toString()).setScale(1, RoundingMode.HALF_UP);
    }

    private static int n(Object v) {
        return ((Number) v).intValue();
    }
}
