package com.vetispilot.returns;

import com.vetispilot.audit.AuditLogger;
import com.vetispilot.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Returns from request to refund (US-18, US-19, US-47 – US-49; docs/analysis/06-prototype-decisions.md §6):
 * <pre>
 * channel: return request ─▶ REQUESTED ─▶ branch approves ─▶ APPROVED + handover ASSIGNING
 *                                     └─▶ branch rejects with a reason ─▶ REJECTED
 * channel: courier ASSIGNING ─▶ ON_WAY ─▶ AT_STORE
 * branch : at the store, every product ticked ─▶ one-time QR code (QR_CREATED)   or   refuse with a reason (REJECTED)
 * courier: scans the code ─▶ RECEIVED ─▶ refund to the customer's card (refunded_at)
 * </pre>
 */
@Service
public class ReturnService {

    public static final List<String> REASONS =
            List.of("DAMAGED", "SPOILED", "EXPIRED", "WRONG_PRODUCT", "MISSING_PRODUCT", "COLD_CHAIN");
    private static final Map<String, String> COURIER_FROM = Map.of("ON_WAY", "ASSIGNING", "AT_STORE", "ON_WAY");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ReturnRepository repo;
    private final AuditLogger audit;

    public ReturnService(ReturnRepository repo, AuditLogger audit) {
        this.repo = repo;
        this.audit = audit;
    }

    // ---------- reading ----------

    @Transactional(readOnly = true)
    public List<ReturnViews.Detail> list(long branchId, String channel, String status) {
        String ch = blankToNull(channel);
        String st = blankToNull(status);
        return repo.list(branchId, ch, st).stream().map(this::detail).toList();
    }

    @Transactional(readOnly = true)
    public ReturnViews.Detail detail(long branchId, long returnId) {
        return detail(head(branchId, returnId));
    }

    // ---------- decisions of the branch (US-19) ----------

    public record Reason(@NotBlank @Size(min = 3, max = 300) String reason) { }

    @Transactional
    public ReturnViews.Detail approve(long userId, long branchId, long returnId, String ip) {
        var h = head(branchId, returnId);
        if (repo.approve(returnId, userId) == 0) {
            throw wrong("Return " + h.returnNo() + " is " + h.status() + "; only a REQUESTED return can be approved.");
        }
        repo.createHandover(returnId);                       // the channel now sends a courier
        audit.log(userId, "RETURN_APPROVED", "RETURN", returnId, ip);
        return detail(branchId, returnId);
    }

    @Transactional
    public ReturnViews.Detail reject(long userId, long branchId, long returnId, String reason, String ip) {
        var h = head(branchId, returnId);
        if (repo.reject(returnId, userId, reason.trim()) == 0) {
            throw wrong("Return " + h.returnNo() + " is " + h.status() + "; only a REQUESTED return can be rejected.");
        }
        audit.log(userId, "RETURN_REJECTED", "RETURN", returnId, ip);
        return detail(branchId, returnId);
    }

    // ---------- handover at the store (US-48) ----------

    /** @param allChecked the employee ticked every returned product */
    public record QrRequest(boolean allChecked) { }

    @Transactional
    public ReturnViews.Qr createQr(long userId, long branchId, long returnId, boolean allChecked, String ip) {
        var h = head(branchId, returnId);
        var ho = repo.handover(returnId).orElseThrow(() -> wrong("Return " + h.returnNo() + " has no courier yet; approve it first."));
        if (!ho.status().equals("AT_STORE")) {
            throw new ApiException(HttpStatus.CONFLICT, "COURIER_NOT_AT_STORE",
                    "The QR code can only be created while the courier is at the store (now: " + ho.status() + ").");
        }
        if (!allChecked) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "ITEMS_NOT_CHECKED", "Tick every returned product first.");
        }
        byte[] raw = new byte[18];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);   // 24 characters, one time only
        if (repo.createQr(returnId, sha256(token), userId) == 0) {
            throw wrong("The handover changed in the meantime, please reload.");
        }
        audit.log(userId, "RETURN_QR_CREATED", "RETURN", returnId, ip);
        return new ReturnViews.Qr(token, "panel.html#courier=" + token, detail(branchId, returnId));
    }

    /** Broken, different or missing goods: no QR code, no refund. */
    @Transactional
    public ReturnViews.Detail refuseHandover(long userId, long branchId, long returnId, String reason, String ip) {
        var h = head(branchId, returnId);
        if (repo.refuseHandover(returnId, userId, reason.trim()) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "COURIER_NOT_AT_STORE",
                    "Return " + h.returnNo() + " can only be refused while the courier is at the store.");
        }
        audit.log(userId, "RETURN_HANDOVER_REFUSED", "RETURN", returnId, ip);
        return detail(branchId, returnId);
    }

    // ---------- the courier scans the QR code (US-48, US-49) ----------

    public record Token(@NotBlank String token) { }

    /** What the courier sees: no prices of other orders, no customer data – only this return. */
    public record CourierView(String returnNo, String orderNo, String channel, String status, List<ReturnViews.Line> items,
                              BigDecimal refundAmount) { }

    @Transactional
    public CourierView confirmByCourier(String token, String ip) {
        long returnId = repo.receiveByToken(sha256(token.trim()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "INVALID_CODE",
                        "This code is not valid or was already used."));
        repo.markRefunded(returnId);                         // the channel refunds the customer's card
        audit.log(null, "RETURN_RECEIVED", "RETURN", returnId, ip);
        audit.log(null, "RETURN_REFUNDED", "RETURN", returnId, ip);
        return courierView(returnId);
    }

    /** Before scanning: the courier sees the return the code belongs to (only while the code is still valid). */
    @Transactional(readOnly = true)
    public CourierView previewForCourier(String token) {
        long returnId = repo.returnByValidToken(sha256(token.trim()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "INVALID_CODE", "This code is not valid or was already used."));
        return courierView(returnId);
    }

    // ---------- requests and courier updates from the channel (US-18) ----------

    public record RequestItem(@NotBlank String sku, @Positive @Max(99) int quantity) { }

    public record ChannelRequest(@NotBlank @Size(max = 40) String returnNo, @NotBlank @Size(max = 40) String orderNo,
                                 Integer part, @NotEmpty List<@Valid RequestItem> items, @NotBlank String reasonCode,
                                 @NotBlank @Size(max = 500) String customerReason) { }

    public record ChannelReceipt(long returnId, String returnNo, String status, boolean duplicate, BigDecimal refundAmount) { }

    @Transactional
    public ChannelReceipt request(short channelId, String channelCode, ChannelRequest in, String ip) {
        var known = repo.findByChannelNo(channelId, in.returnNo().trim());
        if (known.isPresent()) {                             // the same request again (network retry): no copy
            var h = repo.headAnyBranch(known.get()).orElseThrow();
            return new ChannelReceipt(h.id(), h.returnNo(), h.status(), true, h.refund());
        }
        String code = in.reasonCode().trim().toUpperCase(Locale.ROOT);
        if (!REASONS.contains(code)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_REASON", "Return reasons: " + REASONS);
        }
        int part = in.part() == null ? 1 : in.part();
        var order = repo.deliveredPart(channelId, in.orderNo().trim(), part)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_ORDER", "Unknown order: " + in.orderNo()));
        if (!order.status().equals("DELIVERED")) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_DELIVERED",
                    "Only a delivered order can be returned (now: " + order.status() + ").");
        }
        Map<String, ReturnRepository.ReturnableLine> lines = new LinkedHashMap<>();
        repo.returnableLines(order.id()).forEach(l -> lines.put(l.sku(), l));
        Map<String, Integer> qty = new LinkedHashMap<>();
        in.items().forEach(i -> qty.merge(i.sku().trim().toUpperCase(Locale.ROOT), i.quantity(), Integer::sum));
        BigDecimal refund = BigDecimal.ZERO;
        for (var e : qty.entrySet()) {
            var l = lines.get(e.getKey());
            if (l == null) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "NOT_IN_ORDER", e.getKey() + " is not in " + in.orderNo());
            }
            int left = l.delivered() - l.alreadyReturned();
            if (e.getValue() > left) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "TOO_MANY",
                        e.getKey() + ": " + e.getValue() + " returned, only " + left + " delivered and not returned yet.");
            }
            refund = refund.add(l.unitPrice().multiply(BigDecimal.valueOf(e.getValue())));
        }
        long returnId = repo.insertReturn(order.id(), in.returnNo().trim(), code, in.customerReason().trim(), refund);
        for (var e : qty.entrySet()) {
            repo.insertLine(returnId, lines.get(e.getKey()).itemId(), e.getValue());
        }
        audit.log(null, "RETURN_REQUESTED", "RETURN", returnId, ip, "{\"channel\":\"" + channelCode + "\"}");
        return new ChannelReceipt(returnId, in.returnNo(), "REQUESTED", false, refund);
    }

    public record CourierUpdate(@NotBlank String returnNo, @NotBlank String state, @Size(max = 80) String courierName) { }

    public record CourierReceipt(String returnNo, String state, boolean changed) { }

    @Transactional
    public CourierReceipt courierUpdate(short channelId, CourierUpdate in, String ip) {
        long returnId = repo.findByChannelNo(channelId, in.returnNo().trim())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_RETURN", "Unknown return: " + in.returnNo()));
        String state = in.state().trim().toUpperCase(Locale.ROOT);
        String from = COURIER_FROM.get(state);
        if (from == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_STATE", "A channel can send ON_WAY or AT_STORE.");
        }
        var ho = repo.handover(returnId)
                .orElseThrow(() -> wrong(in.returnNo() + " is not approved yet; no courier is needed."));
        if (ho.status().equals(state)) {
            return new CourierReceipt(in.returnNo(), state, false);
        }
        String courier = in.courierName() == null || in.courierName().isBlank() ? null : in.courierName().trim();
        if (!ho.status().equals(from) || repo.courierStep(returnId, from, state, courier) == 0) {
            throw wrong(in.returnNo() + ": courier is " + ho.status() + "; " + state + " needs " + from + ".");
        }
        audit.log(null, "RETURN_COURIER_" + state, "RETURN", returnId, ip);
        return new CourierReceipt(in.returnNo(), state, true);
    }

    // ---------- helpers ----------

    private ReturnRepository.Head head(long branchId, long returnId) {
        return repo.head(branchId, returnId).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "RETURN_NOT_FOUND", "Return " + returnId + " not found in this branch."));
    }

    private ReturnViews.Detail detail(ReturnRepository.Head h) {
        var ho = repo.handover(h.id()).map(x -> new ReturnViews.Handover(x.status(), x.courierName(), x.qrCreatedAt(),
                x.receivedAt(), x.rejectedAt(), x.rejectionReason())).orElse(null);
        return new ReturnViews.Detail(h.id(), h.returnNo(), h.orderId(), h.orderNo(), h.channel(), h.status(), h.reasonCode(),
                h.customerReason(), h.refund(), h.requestedAt(), h.decidedAt(), h.decidedBy(), h.rejectionReason(),
                h.refundedAt(), repo.lines(h.id()), ho);
    }

    private CourierView courierView(long returnId) {
        var h = repo.headAnyBranch(returnId).orElseThrow();
        var ho = repo.handover(returnId).orElseThrow();
        return new CourierView(h.returnNo(), h.orderNo(), h.channel(), ho.status(), repo.lines(returnId), h.refund());
    }

    private static ApiException wrong(String message) {
        return new ApiException(HttpStatus.CONFLICT, "WRONG_STATUS", message);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim().toUpperCase(Locale.ROOT);
    }

    static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
