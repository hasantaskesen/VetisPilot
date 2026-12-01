package com.vetispilot.channel;

import com.vetispilot.audit.AuditLogger;
import com.vetispilot.common.ApiException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Status messages from a channel (US-11, the channel part of US-12; docs/analysis/04-order-process.md §3 and §5):
 * <ul>
 *   <li>ON_THE_WAY – the courier picked up a READY order (one message per part of a split order)</li>
 *   <li>DELIVERED – the customer has it; from now on it counts as revenue</li>
 *   <li>CANCELLED – the customer cancelled in the app or the address is wrong; only before READY (E6), never after (E7:
 *       that is a return); a split order is cancelled as a whole; never counts against the store score</li>
 * </ul>
 * A status that does not fit is refused and logged (E8). The same message twice changes nothing the second time.
 */
@Service
public class ChannelStatusService {

    /** @param part needed for ON_THE_WAY / DELIVERED of a split order – every part has its own courier */
    public record StatusMessage(@NotBlank @Size(max = 40) String orderNo, Integer part, @NotBlank String status,
                                String reason, @Size(max = 80) String courierName) { }

    public record StatusReceipt(String orderNo, Integer part, String status, boolean changed, int partsChanged) { }

    /** What the channel may report, and from which status. */
    private static final Map<String, String> FROM = Map.of("ON_THE_WAY", "READY", "DELIVERED", "ON_THE_WAY");
    private static final List<String> CHANNEL_REASONS = List.of("CUSTOMER_CANCELLED", "WRONG_ADDRESS");

    private final ChannelOrderRepository repo;
    private final AuditLogger audit;

    public ChannelStatusService(ChannelOrderRepository repo, AuditLogger audit) {
        this.repo = repo;
        this.audit = audit;
    }

    @Transactional
    public StatusReceipt apply(String channelCode, StatusMessage msg, String ip) {
        short channelId = repo.channelId(channelCode)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_CHANNEL", "Unknown channel: " + channelCode));
        String status = msg.status().trim().toUpperCase(Locale.ROOT);
        List<ChannelOrderRepository.Row> rows = repo.rows(channelId, msg.orderNo().trim());
        if (rows.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_ORDER", "Unknown order: " + msg.orderNo());
        }
        if (status.equals("CANCELLED")) {
            return cancel(channelCode, msg, rows, ip);
        }
        if (!FROM.containsKey(status)) {
            throw refused(channelCode, msg, "UNKNOWN_STATUS", "A channel can send ON_THE_WAY, DELIVERED or CANCELLED.", ip);
        }

        boolean split = rows.size() > 1;
        if (split && msg.part() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PART_REQUIRED",
                    msg.orderNo() + " is split into " + rows.size() + " parts; say which part the courier has.");
        }
        int part = msg.part() == null ? 1 : msg.part();
        ChannelOrderRepository.Row row = rows.stream()
                .filter(r -> (r.splitPart() == null ? 1 : r.splitPart()) == part).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_PART", msg.orderNo() + " has no part " + part));

        if (row.status().equals(status)) {
            return new StatusReceipt(msg.orderNo(), split ? part : null, status, false, 0);   // retry: already done
        }
        String from = FROM.get(status);
        if (!row.status().equals(from) || repo.moveStatus(row.id(), from, status) == 0) {
            throw refused(channelCode, msg, "STATUS_NOT_ALLOWED",
                    msg.orderNo() + (split ? " part " + part : "") + " is " + row.status() + "; " + status + " needs " + from + ".", ip);
        }
        String note = msg.courierName() == null || msg.courierName().isBlank() ? null : "Courier " + msg.courierName().trim();
        repo.addChannelHistory(row.id(), from, status, note);
        audit.log(null, "ORDER_" + status + "_FROM_CHANNEL", "ORDER", row.id(), ip, "{\"channel\":\"" + channelCode + "\"}");
        return new StatusReceipt(msg.orderNo(), split ? part : null, status, true, 1);
    }

    /** E6 / E7: before READY the whole order is cancelled, from READY on it is refused (a return instead). */
    private StatusReceipt cancel(String channelCode, StatusMessage msg, List<ChannelOrderRepository.Row> rows, String ip) {
        String reason = msg.reason() == null ? "" : msg.reason().trim().toUpperCase(Locale.ROOT);
        if (!CHANNEL_REASONS.contains(reason)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "REASON_NOT_ALLOWED", "A channel cancels with " + CHANNEL_REASONS + ".");
        }
        if (rows.stream().allMatch(r -> r.status().equals("CANCELLED"))) {
            return new StatusReceipt(msg.orderNo(), null, "CANCELLED", false, 0);   // retry: already cancelled
        }
        var late = rows.stream().filter(r -> !List.of("PENDING", "PICKING", "CANCELLED").contains(r.status())).findFirst();
        if (late.isPresent()) {
            throw refused(channelCode, msg, "STATUS_NOT_ALLOWED", msg.orderNo() + " is already " + late.get().status()
                    + "; after READY the customer returns the products instead (E7).", ip);
        }
        int changed = 0;
        for (var r : rows) {
            if (r.status().equals("CANCELLED")) {
                continue;
            }
            repo.cancelByChannel(r.id(), reason);
            repo.addChannelHistory(r.id(), r.status(), "CANCELLED", reason);
            audit.log(null, "ORDER_CANCELLED_BY_CHANNEL", "ORDER", r.id(), ip,
                    "{\"channel\":\"" + channelCode + "\",\"reason\":\"" + reason + "\"}");
            changed++;
        }
        return new StatusReceipt(msg.orderNo(), null, "CANCELLED", true, changed);
    }

    /** E8: refused and written to the audit log. */
    private ApiException refused(String channelCode, StatusMessage msg, String code, String text, String ip) {
        audit.log(null, "CHANNEL_STATUS_REFUSED", "CHANNEL", null, ip, "{\"channel\":\"" + channelCode + "\",\"order\":\""
                + msg.orderNo().replace("\"", "") + "\",\"status\":\"" + msg.status().replace("\"", "") + "\"}");
        return new ApiException(HttpStatus.CONFLICT, code, text);
    }
}
