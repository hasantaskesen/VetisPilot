package com.vetispilot.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;

/**
 * End-to-end flows over HTTP against the real database: login, signed channel orders, discounts, split orders,
 * returns with QR handover, reports and reviews – and the database rules that hold even without the backend.
 * Every test uses its own order / return numbers, so the tests do not depend on each other.
 */
class ApiFlowIntegrationTest extends RealDatabaseTest {

    @Test
    void everyMigrationRanAndTheDemoDataIsThere() {
        assertThat(sql.queryForObject("SELECT count(*) FROM flyway_schema_history WHERE NOT success", Integer.class)).isZero();
        assertThat(sql.queryForObject("SELECT max(version::int) FROM flyway_schema_history", Integer.class)).isGreaterThanOrEqualTo(10);
        assertThat(sql.queryForList("SELECT code FROM channels ORDER BY id", String.class)).containsExactly("HTGO", "GK");
    }

    @Test
    void loginGuardsTheApi() {
        assertThat(send(HttpMethod.POST, "/api/v1/auth/login", null,
                "{\"email\":\"nadia.brenner@lindenkorb.example\",\"password\":\"wrong\"}").status()).isEqualTo(401);
        assertThat(send(HttpMethod.GET, "/api/v1/orders", null, null).status()).isEqualTo(401);
        assertThat(send(HttpMethod.GET, "/api/v1/orders", nadia(), null).status()).isEqualTo(200);
    }

    @Test
    void signedOrderIsStoredOnceWithTheDiscountedPrice() {
        String token = nadia();
        var started = send(HttpMethod.POST, "/api/v1/discounts", token,
                "{\"channel\":\"HTGO\",\"scope\":\"PRODUCTS\",\"skus\":[\"DRY-001\"],\"type\":\"PERCENT\",\"value\":30,\"minutes\":60}");
        assertThat(started.status()).isEqualTo(201);
        long discountId = started.body().path("discount").path("id").asLong();
        // one running discount per product and channel
        assertThat(send(HttpMethod.POST, "/api/v1/discounts", token,
                "{\"channel\":\"HTGO\",\"scope\":\"PRODUCTS\",\"skus\":[\"DRY-001\"],\"type\":\"PERCENT\",\"value\":10,\"minutes\":60}")
                .body().path("error").asText()).isEqualTo("ALL_IN_DISCOUNT");

        String order = "{\"orderNo\":\"IT-1001\",\"branchId\":" + branchId() + ",\"items\":[{\"sku\":\"DRY-001\",\"quantity\":2}]}";
        assertThat(channel("HTGO", "/orders", order, true).status()).isEqualTo(401);           // wrong signature
        assertThat(channel("HTGO", "/orders", order, false).status()).isEqualTo(201);
        var again = channel("HTGO", "/orders", order, false);                                   // the channel sends it twice
        assertThat(again.status()).isEqualTo(200);
        assertThat(again.body().path("duplicate").asBoolean()).isTrue();

        assertThat(sql.queryForObject("SELECT count(*) FROM orders WHERE external_order_no = 'IT-1001'", Integer.class)).isEqualTo(1);
        var line = sql.queryForMap("""
                SELECT i.unit_price, i.discount_id FROM order_items i JOIN orders o ON o.id = i.order_id
                 WHERE o.external_order_no = 'IT-1001'""");
        assertThat((BigDecimal) line.get("unit_price")).isEqualByComparingTo("0.90");          // 1.29 − 30 %
        assertThat(((Number) line.get("discount_id")).longValue()).isEqualTo(discountId);

        assertThat(send(HttpMethod.POST, "/api/v1/discounts/" + discountId + "/stop", token, null).status()).isEqualTo(200);
        assertThat(sql.queryForObject("""
                SELECT i.unit_price FROM order_items i JOIN orders o ON o.id = i.order_id
                 WHERE o.external_order_no = 'IT-1001'""", BigDecimal.class)).isEqualByComparingTo("0.90");   // placed orders keep their price
    }

    @Test
    void aBigOrderIsSplitAndCancelledAsAWhole() {
        String order = "{\"orderNo\":\"IT-2001\",\"branchId\":" + branchId() + ",\"items\":[{\"sku\":\"BEV-003\",\"quantity\":8}]}";
        var receipt = channel("HTGO", "/orders", order, false);
        assertThat(receipt.status()).isEqualTo(201);
        assertThat(receipt.body().path("parts").asInt()).isEqualTo(3);                          // 8 × 5.2 L = 41.6 L → 3 couriers

        long firstPart = receipt.body().path("orderId").asLong();
        var cancel = send(HttpMethod.POST, "/api/v1/orders/" + firstPart + "/cancel", nadia(), "{\"reason\":\"BRANCH_OVERLOADED\"}");
        assertThat(cancel.status()).isEqualTo(200);
        assertThat(sql.queryForList("SELECT status FROM orders WHERE external_order_no = 'IT-2001'", String.class))
                .hasSize(3).containsOnly("CANCELLED");
    }

    @Test
    void returnGoesFromRequestToRefundWithAOneTimeCode() {
        String token = nadia();
        var req = channel("HTGO", "/returns", """
                {"returnNo":"IT-R1","orderNo":"HT-10440","items":[{"sku":"DRY-001","quantity":1}],
                 "reasonCode":"SPOILED","customerReason":"Milk was sour."}""", false);
        assertThat(req.status()).isEqualTo(201);
        assertThat(req.body().path("refundAmount").decimalValue()).isEqualByComparingTo("1.29");
        long id = req.body().path("returnId").asLong();

        assertThat(send(HttpMethod.POST, "/api/v1/returns/" + id + "/qr", token, "{\"allChecked\":true}").status()).isEqualTo(409);  // not approved yet
        assertThat(send(HttpMethod.POST, "/api/v1/returns/" + id + "/approve", token, null).status()).isEqualTo(200);
        for (String step : List.of("ON_WAY", "AT_STORE")) {
            assertThat(channel("HTGO", "/return-status", "{\"returnNo\":\"IT-R1\",\"state\":\"" + step + "\"}", false).status()).isEqualTo(200);
        }
        var qr = send(HttpMethod.POST, "/api/v1/returns/" + id + "/qr", token, "{\"allChecked\":true}");
        assertThat(qr.status()).isEqualTo(200);
        String code = qr.body().path("token").asText();
        assertThat(sql.queryForObject("SELECT count(*) FROM return_handovers WHERE token_hash = encode(sha256(convert_to(?, 'UTF8')), 'hex')",
                Integer.class, code)).as("only the hash of the code is stored").isEqualTo(1);

        assertThat(send(HttpMethod.POST, "/api/v1/handover/confirm", null, "{\"token\":\"" + code + "\"}").status()).isEqualTo(200);
        assertThat(send(HttpMethod.POST, "/api/v1/handover/confirm", null, "{\"token\":\"" + code + "\"}").status()).isEqualTo(404);  // once only
        assertThat(sql.queryForObject("SELECT refunded_at IS NOT NULL FROM returns WHERE id = ?", Boolean.class, id)).isTrue();
    }

    @Test
    void reportsAndReviewsAreCountedFromTheDatabase() {
        String token = nadia();
        var reviews = send(HttpMethod.GET, "/api/v1/reviews?channel=HTGO", token, null).body();
        assertThat(reviews.path("count").asInt()).isEqualTo(8);
        assertThat(reviews.path("average").decimalValue()).isEqualByComparingTo("4.8");

        var year = send(HttpMethod.GET, "/api/v1/reports?channel=GK&period=YEAR", token, null).body().path("totals");
        int live = year.path("orders").asInt() - year.path("cancelled").asInt();
        assertThat(live).isPositive();
        assertThat(year.path("avgBasket").decimalValue()).isEqualByComparingTo(
                year.path("revenue").decimalValue().divide(BigDecimal.valueOf(live), 2, java.math.RoundingMode.HALF_UP));
        assertThat(send(HttpMethod.GET, "/api/v1/reports?channel=GK&period=DECADE", token, null).status()).isEqualTo(400);
    }

    @Test
    void aProductPastItsBestBeforeDateIsNeverSold() {
        String token = nadia();
        sql.update("UPDATE branch_stock SET best_before = current_date - 1 WHERE product_id = (SELECT id FROM products WHERE sku = 'HSH-006')");
        try {
            var hsh = send(HttpMethod.GET, "/api/v1/products", token, null).body().findParents("sku").stream()
                    .filter(p -> "HSH-006".equals(p.path("sku").asText())).findFirst().orElseThrow();
            assertThat(hsh.path("onSale").path("HTGO").asBoolean()).isFalse();
            assertThat(hsh.path("onSale").path("GK").asBoolean()).isFalse();
            assertThat(send(HttpMethod.PATCH, "/api/v1/products/HSH-006/sale", token, "{\"channel\":\"HTGO\",\"onSale\":true}")
                    .body().path("error").asText()).isEqualTo("PRODUCT_EXPIRED");
            assertThat(send(HttpMethod.POST, "/api/v1/discounts", token,
                    "{\"channel\":\"GK\",\"scope\":\"PRODUCTS\",\"skus\":[\"HSH-006\"],\"type\":\"PERCENT\",\"value\":50,\"minutes\":60}")
                    .body().path("error").asText()).isEqualTo("NO_PRODUCTS");

            String order = "{\"orderNo\":\"IT-3001\",\"branchId\":" + branchId() + ",\"items\":[{\"sku\":\"BEV-006\",\"quantity\":1},{\"sku\":\"HSH-006\",\"quantity\":1}]}";
            var refused = channel("GK", "/orders", order, false);
            assertThat(refused.status()).isEqualTo(422);
            assertThat(refused.body().path("error").asText()).isEqualTo("PRODUCT_EXPIRED");
            assertThat(sql.queryForObject("SELECT count(*) FROM orders WHERE external_order_no = 'IT-3001'", Integer.class)).isZero();

            // second lock: an order line written straight in SQL is refused by the trigger (V11)
            assertThatThrownBy(() -> sql.update("""
                    INSERT INTO order_items (order_id, product_id, quantity, unit_price)
                    SELECT o.id, p.id, 1, p.price FROM orders o, products p
                     WHERE o.external_order_no = 'HT-10481' AND p.sku = 'HSH-006'""")
            ).isInstanceOf(DataAccessException.class).hasMessageContaining("PRODUCT_EXPIRED");
        } finally {
            sql.update("UPDATE branch_stock SET best_before = current_date + 120 WHERE product_id = (SELECT id FROM products WHERE sku = 'HSH-006')");
        }
    }

    @Test
    void theDatabaseRulesHoldEvenWithoutTheBackend() {
        // more than 70 % off: CHECK constraint
        assertThatThrownBy(() -> sql.update("""
                INSERT INTO discounts (branch_id, channel_id, scope, type, value, ends_at, created_by)
                SELECT b.id, 1, 'ALL', 'PERCENT', 80, now() + interval '1 hour', u.id
                  FROM branches b, users u WHERE b.name = 'Berlin-Spandau' AND u.email = 'nadia.brenner@lindenkorb.example'""")
        ).isInstanceOf(DataAccessException.class);
        // "customer unreachable" without the two logged calls: trigger orders_cancel_guard
        assertThatThrownBy(() -> sql.update("""
                UPDATE orders SET status = 'CANCELLED', cancelled_by = 'BRANCH', cancel_reason = 'CUSTOMER_UNREACHABLE'
                 WHERE external_order_no = 'HT-10481'""")
        ).isInstanceOf(DataAccessException.class);
        assertThat(sql.queryForObject("SELECT status FROM orders WHERE external_order_no = 'HT-10481'", String.class)).isEqualTo("PENDING");
    }
}
