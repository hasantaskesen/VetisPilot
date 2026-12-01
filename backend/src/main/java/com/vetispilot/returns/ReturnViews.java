package com.vetispilot.returns;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** What the return screens get (S-08 returns, S-21 return handover). */
public final class ReturnViews {

    private ReturnViews() { }

    /** One returned product: quantity × the price on the order line (US-47). */
    public record Line(String sku, Map<String, String> name, Map<String, String> size, int quantity,
                       BigDecimal unitPrice, BigDecimal amount) { }

    /** Where the returned products are (US-48): ASSIGNING, ON_WAY, AT_STORE, QR_CREATED, RECEIVED or REJECTED. */
    public record Handover(String status, String courierName, Instant qrCreatedAt, Instant receivedAt,
                           Instant rejectedAt, String rejectionReason) { }

    public record Detail(long id, String returnNo, long orderId, String orderNo, String channel, String status,
                         String reasonCode, String customerReason, BigDecimal refundAmount, Instant requestedAt,
                         Instant decidedAt, String decidedBy, String rejectionReason, Instant refundedAt,
                         List<Line> items, Handover handover) { }

    /** Answer of "create QR code": the one-time code is shown once and never stored in plain text. */
    public record Qr(String token, String courierUrl, Detail returnDetail) { }
}
