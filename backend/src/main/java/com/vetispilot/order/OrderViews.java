package com.vetispilot.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** What the order screens get from the API (screens S-04 order list and S-05 order details). */
public final class OrderViews {

    private OrderViews() { }

    /** One row of the order list. {@code waitingMinutes} is only set while the order is PENDING (US-42). */
    public record Summary(long id, String orderNo, Integer splitPart, String channel, String status,
                          Instant receivedAt, Integer waitingMinutes, int itemCount, BigDecimal total) { }

    /** The list for one tab plus the numbers on all tabs (US-07). */
    public record ListResult(String tab, Map<String, Integer> counts, List<Summary> orders) { }

    /** An order line; the picked values are filled once the order is ready. */
    public record Line(String sku, Map<String, String> name, Map<String, String> size, int quantity,
                       BigDecimal unitPrice, BigDecimal lineTotal, String lineStatus,
                       Integer pickedQuantity, BigDecimal pickedWeightKg, BigDecimal finalAmount) { }

    /** One status change: who, when, from what, to what (US-08). */
    public record HistoryEntry(String from, String to, String source, String userName, Instant at, String note) { }

    /** One logged call to the customer (US-35). */
    public record Call(String purpose, String result, String answer, String calledBy, Instant at, String note) { }

    public record Detail(long id, String orderNo, Integer splitPart, String channel, String status, Instant receivedAt,
                         String customerNote, BigDecimal total, BigDecimal finalAmount, Integer bagCount, String cancelReason,
                         List<Line> items, List<HistoryEntry> history, List<Call> calls) { }
}
