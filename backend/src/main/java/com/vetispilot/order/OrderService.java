package com.vetispilot.order;

import com.vetispilot.audit.AuditLogger;
import com.vetispilot.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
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
                repo.lines(orderId), repo.history(orderId), repo.calls(orderId));
    }

    // ---------- customer calls (US-35) ----------

    public record CallRequest(@NotBlank String purpose, @NotBlank String result, String answer, @Size(max = 300) String note) { }

    private static final List<String> PURPOSES = List.of("MISSING_ITEM", "WEIGHT", "AMOUNT_DROP", "CANCELLATION");
    private static final List<String> RESULTS = List.of("REACHED", "NO_ANSWER");
    private static final List<String> ANSWERS = List.of("AGREED_REPLACEMENT", "AGREED_REMOVAL", "AGREED_CANCELLATION", "DECLINED");

    /** Every call is written down: it is the proof for removed products, a big drop and cancellations. */
    @Transactional
    public OrderViews.Detail logCall(long userId, long branchId, long orderId, CallRequest call) {
        OrderRepository.Head h = repo.head(branchId, orderId).orElseThrow(() -> notFound(orderId));
        if (!List.of("PENDING", "PICKING").contains(h.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "WRONG_STATUS", "Calls are logged only while the order is open.");
        }
        String purpose = call.purpose().trim().toUpperCase(Locale.ROOT);
        String result = call.result().trim().toUpperCase(Locale.ROOT);
        String answer = call.answer() == null || call.answer().isBlank() ? null : call.answer().trim().toUpperCase(Locale.ROOT);
        if (!PURPOSES.contains(purpose) || !RESULTS.contains(result) || (answer != null && !ANSWERS.contains(answer))
                || result.equals("REACHED") != (answer != null)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CALL",
                    "purpose " + PURPOSES + ", result " + RESULTS + "; an answer " + ANSWERS + " only when REACHED.");
        }
        repo.insertCall(orderId, purpose, result, answer, userId, call.note());
        return detail(branchId, orderId);
    }

    // ---------- cancellation by the branch (US-12, PD-09) ----------

    /** The reasons the branch is offered; WRONG_ADDRESS and CUSTOMER_CANCELLED come only from the channel. */
    public static final List<String> BRANCH_REASONS = List.of("BRANCH_OVERLOADED", "CUSTOMER_UNREACHABLE", "ITEM_MISSING");
    private static final long TWO_MINUTES = 120;

    public record CancelRequest(@NotBlank String reason) { }

    /**
     * <ul>
     *   <li>BRANCH_OVERLOADED – at once, no call; counts against the store score</li>
     *   <li>CUSTOMER_UNREACHABLE – 2 unanswered calls at least 2 minutes apart; does not count</li>
     *   <li>ITEM_MISSING – 2 calls at least 2 minutes apart, or the customer agreed to cancel; counts</li>
     *   <li>only PENDING or PICKING orders; from READY on cancelling is not possible (rule A5)</li>
     *   <li>a split order is cancelled as a whole: all open parts together; not at all if a part is already READY</li>
     *   <li>the calls of all parts count together (same customer)</li>
     * </ul>
     * The same rules are checked again by the database trigger orders_cancel_guard – two locks on one door.
     */
    @Transactional
    public OrderViews.Detail cancel(long userId, long branchId, long orderId, String reasonIn, String ip) {
        String reason = reasonIn.trim().toUpperCase(Locale.ROOT);
        if (!BRANCH_REASONS.contains(reason)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "REASON_NOT_ALLOWED",
                    "The branch can cancel only with " + BRANCH_REASONS + "; wrong address and customer cancellations come from the channel.");
        }
        OrderRepository.Head h = repo.head(branchId, orderId).orElseThrow(() -> notFound(orderId));
        if (!List.of("PENDING", "PICKING").contains(h.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "WRONG_STATUS",
                    "Order " + h.orderNo() + " is " + h.status() + "; from READY on it cannot be cancelled.");
        }
        // all parts of a split order go together – if one is already READY or later, none can be cancelled (rule A5)
        List<OrderRepository.Part> parts = repo.parts(orderId);
        List<OrderRepository.Part> open = parts.stream().filter(p -> List.of("PENDING", "PICKING").contains(p.status())).toList();
        var gone = parts.stream().filter(p -> !p.status().equals("CANCELLED") && !open.contains(p)).findFirst();
        if (gone.isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "PART_NOT_OPEN", "Part " + gone.get().splitPart() + " of " + h.orderNo()
                    + " is already " + gone.get().status() + "; a split order can only be cancelled as a whole.");
        }
        OrderRepository.CallStats calls = repo.callStats(orderId);
        if (reason.equals("CUSTOMER_UNREACHABLE")
                && (calls.noAnswer() < 2 || calls.spanNoAnswerSeconds() < TWO_MINUTES)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "CALLS_NEEDED",
                    "2 unanswered calls at least 2 minutes apart are needed (" + calls.noAnswer() + " logged).");
        }
        if (reason.equals("ITEM_MISSING") && !calls.agreedToCancel()
                && (calls.all() < 2 || calls.spanAllSeconds() < TWO_MINUTES)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "CALLS_NEEDED",
                    "2 calls at least 2 minutes apart, or the customer's consent, are needed (" + calls.all() + " logged).");
        }
        // a split order is ONE order for the customer: every open part is cancelled together
        for (OrderRepository.Part p : open) {
            if (repo.cancelByBranch(branchId, p.id(), reason) == 0) {
                throw new ApiException(HttpStatus.CONFLICT, "WRONG_STATUS", "The order changed in the meantime, please reload.");
            }
            String note = p.id() == orderId || h.splitPart() == null ? reason : reason + " · with part " + h.splitPart();
            repo.addHistory(p.id(), p.status(), "CANCELLED", userId, note);
            boolean counts = repo.affectsStoreScore(p.id()).orElse(false);
            audit.log(userId, "ORDER_CANCELLED", "ORDER", p.id(), ip, "{\"reason\":\"" + reason + "\",\"affectsStoreScore\":" + counts
                    + (p.splitPart() == null ? "" : ",\"part\":" + p.splitPart() + ",\"of\":" + parts.size()) + "}");
        }
        return detail(branchId, orderId);
    }

    // ---------- ready with amount protection (US-10, US-44, US-45) ----------

    /** What the employee picked for one order line. weightKg only for weighed products. */
    public record PickedLine(@NotBlank String sku, @Min(0) int picked, @DecimalMin("0.001") BigDecimal weightKg) { }

    /** @param customerOk the tick "customer informed and agreed" – needed when products are missing or the total drops by more than 15 % */
    public record ReadyRequest(@Min(0) @Max(20) int bags, @NotEmpty List<@Valid PickedLine> lines, boolean customerOk) { }

    @Transactional
    public OrderViews.Detail markReady(long userId, long branchId, long orderId, ReadyRequest req, String ip) {
        OrderRepository.Head h = repo.head(branchId, orderId).orElseThrow(() -> notFound(orderId));
        if (!h.status().equals("PICKING")) {
            throw new ApiException(HttpStatus.CONFLICT, "WRONG_STATUS",
                    "Order " + h.orderNo() + " is " + h.status() + ", only an order being picked can become ready.");
        }

        // every order line exactly once
        Map<String, PickedLine> picked = new LinkedHashMap<>();
        for (PickedLine p : req.lines()) {
            if (picked.put(p.sku().trim().toUpperCase(Locale.ROOT), p) != null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "DUPLICATE_LINE", "Product " + p.sku() + " is listed twice.");
            }
        }
        List<OrderRepository.PickLine> orderLines = repo.pickLines(orderId);
        List<AmountProtection.Line> lines = new java.util.ArrayList<>();
        for (OrderRepository.PickLine ol : orderLines) {
            PickedLine p = picked.remove(ol.sku());
            if (p == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "LINES_INCOMPLETE", "Missing line for " + ol.sku() + ".");
            }
            if (p.picked() > ol.quantity()) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PICKED_MORE_THAN_ORDERED",
                        ol.sku() + ": " + p.picked() + " picked, " + ol.quantity() + " ordered.");
            }
            BigDecimal kg = ol.nominalKg() == null ? null : p.weightKg();
            lines.add(new AmountProtection.Line(ol.sku(), ol.quantity(), ol.unitPrice(), ol.nominalKg(), p.picked(), kg));
        }
        if (!picked.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_LINE", "Not in this order: " + picked.keySet());
        }

        AmountProtection.Result check = AmountProtection.check(lines);
        for (var l : check.lines()) {
            if (l.weight() == AmountProtection.WeightState.MISSING) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "WEIGHT_MISSING", l.line().sku() + ": enter the weighed kg.");
            }
            if (l.weight() == AmountProtection.WeightState.OUT_OF_RANGE) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "WEIGHT_OUT_OF_RANGE", l.line().sku() + ": "
                        + l.line().weightKg() + " kg, allowed " + l.minKg() + " – " + l.maxKg() + " kg (±10 %).");
            }
        }
        if (check.over()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "AMOUNT_TOO_HIGH",
                    "Products total " + check.productsFinal() + " €, at most " + check.max() + " € (+15 %) is allowed.");
        }
        if (check.needsApproval()) {
            if (repo.callCount(orderId) == 0) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "CALL_NEEDED",
                        "Products are missing or the total is below " + check.low() + " €: call the customer first.");
            }
            if (!req.customerOk()) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "CUSTOMER_APPROVAL_NEEDED",
                        "Tick that the customer was informed and agreed.");
            }
        }

        BigDecimal fee = repo.bagFee(branchId);
        BigDecimal finalAmount = check.productsFinal().add(fee.multiply(BigDecimal.valueOf(req.bags())));
        if (repo.markReady(branchId, orderId, req.bags(), fee, finalAmount, check.needsApproval() ? userId : null) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "WRONG_STATUS", "The order changed in the meantime, please reload.");
        }
        for (int i = 0; i < orderLines.size(); i++) {
            var ol = orderLines.get(i);
            var r = check.lines().get(i);
            int got = r.line().picked();
            String status = got == ol.quantity() ? "PICKED" : got == 0 ? "REMOVED" : "PARTIAL";
            repo.saveLine(ol.itemId(), status, got, r.line().weightKg(), status.equals("PICKED") ? null : "APPROVED",
                    status.equals("REMOVED") ? BigDecimal.ZERO : r.finalAmount());
        }
        repo.addHistory(orderId, "PICKING", "READY", userId);
        audit.log(userId, "ORDER_READY", "ORDER", orderId, ip,
                "{\"final\":" + finalAmount + ",\"bags\":" + req.bags() + ",\"customerOk\":" + check.needsApproval() + "}");
        return detail(branchId, orderId);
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
