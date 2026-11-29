package com.vetispilot.order;

import com.vetispilot.audit.AuditLogger;
import com.vetispilot.common.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Order list, details and the first step of the branch: start picking (US-07, US-08, US-09).
 * Allowed status changes: docs/analysis/04-order-process.md §3.
 */
@Service
public class OrderService {

    /** The tabs of the order list, in screen order. ALL has no status filter. */
    public static final List<String> TABS = List.of("PENDING", "PICKING", "READY", "ALL", "CANCELLED");

    private final OrderRepository repo;
    private final AuditLogger audit;
    private final Clock clock;

    public OrderService(OrderRepository repo, AuditLogger audit, Clock clock) {
        this.repo = repo;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public OrderViews.ListResult list(long branchId, String channel, String tab) {
        String ch = channel == null || channel.isBlank() ? null : channel.trim().toUpperCase(Locale.ROOT);
        String t = tab == null || tab.isBlank() ? "PENDING" : tab.trim().toUpperCase(Locale.ROOT);   // US-07: Pending opens first
        if (!TABS.contains(t)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_TAB", "Unknown tab: " + tab + ". Use one of " + TABS);
        }
        Map<String, Integer> byStatus = repo.countByStatus(branchId, ch);
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String name : TABS) {
            counts.put(name, name.equals("ALL")
                    ? byStatus.values().stream().mapToInt(Integer::intValue).sum()
                    : byStatus.getOrDefault(name, 0));
        }
        var now = clock.instant();
        List<OrderViews.Summary> rows = repo.list(branchId, ch, t.equals("ALL") ? null : t).stream()
                .map(r -> new OrderViews.Summary(r.id(), r.orderNo(), r.splitPart(), r.channel(), r.status(), r.receivedAt(),
                        r.status().equals("PENDING") ? (int) Duration.between(r.receivedAt(), now).toMinutes() : null,
                        r.itemCount(), r.total()))
                .toList();
        return new OrderViews.ListResult(t, counts, rows);
    }

    @Transactional(readOnly = true)
    public OrderViews.Detail detail(long branchId, long orderId) {
        OrderRepository.Head h = repo.head(branchId, orderId).orElseThrow(() -> notFound(orderId));
        return new OrderViews.Detail(h.id(), h.orderNo(), h.splitPart(), h.channel(), h.status(), h.receivedAt(),
                h.customerNote(), h.total(), h.finalAmount(), h.bagCount(), h.cancelReason(),
                repo.lines(orderId), repo.history(orderId));
    }

    /** US-09: PENDING → PICKING. Who and when go into the status history and the audit log. */
    @Transactional
    public OrderViews.Detail startPicking(long userId, long branchId, long orderId, String ip) {
        if (repo.startPicking(branchId, orderId) == 0) {
            OrderRepository.Head h = repo.head(branchId, orderId).orElseThrow(() -> notFound(orderId));
            throw new ApiException(HttpStatus.CONFLICT, "WRONG_STATUS",
                    "Order " + h.orderNo() + " is " + h.status() + ", only a PENDING order can be started.");
        }
        repo.addHistory(orderId, "PENDING", "PICKING", userId);
        audit.log(userId, "ORDER_PICKING_STARTED", "ORDER", orderId, ip);
        return detail(branchId, orderId);
    }

    private static ApiException notFound(long orderId) {
        return new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "Order " + orderId + " not found in this branch.");
    }
}
