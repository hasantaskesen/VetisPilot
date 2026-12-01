package com.vetispilot.channel;

import com.vetispilot.audit.AuditLogger;
import com.vetispilot.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * A channel sends a new order (US-05, docs/analysis/04-order-process.md §4 and §5):
 * <ol>
 *   <li>signature valid and not older than 5 minutes? otherwise 401 and a row in the audit log (E1)</li>
 *   <li>order number already known? then the first confirmation again, nothing new is saved (E2)</li>
 *   <li>branch open? otherwise 409 (E3)</li>
 *   <li>save as PENDING with the price at order time (US-14); out-of-stock lines are saved but flagged (E4)</li>
 * </ol>
 */
@Service
public class ChannelOrderService {

    public record IncomingItem(@NotBlank String sku, @Positive @Max(99) int quantity) { }

    public record IncomingOrder(@NotBlank @Size(max = 40) String orderNo,
                                @NotNull Long branchId,
                                @NotEmpty @Size(max = 100) List<@Valid IncomingItem> items,
                                @Size(max = 500) String customerNote) { }

    /** The confirmation the channel gets back. warnings e.g. ["OUT_OF_STOCK:DRY-003"] */
    /** parts: how many couriers the order needs (1 = not split); orderId is the first part */
    public record Receipt(long orderId, String orderNo, String status, boolean duplicate, int parts, List<String> warnings) { }

    private final ChannelOrderRepository repo;
    private final ChannelProperties props;
    private final AuditLogger audit;
    private final Clock clock;

    public ChannelOrderService(ChannelOrderRepository repo, ChannelProperties props, AuditLogger audit, Clock clock) {
        this.repo = repo;
        this.props = props;
        this.audit = audit;
        this.clock = clock;
    }

    /** Rule R5: only a correctly signed, fresh request gets through. Returns the channel code in upper case. */
    public String verify(String channel, String timestamp, String signature, String body, String ip) {
        String code = channel.trim().toUpperCase(Locale.ROOT);
        String key = props.secretOf(code);
        if (key == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_CHANNEL", "Unknown channel: " + code);
        }
        long sentAt;
        try {
            sentAt = Long.parseLong(timestamp == null ? "" : timestamp.trim());
        } catch (NumberFormatException e) {
            sentAt = Long.MIN_VALUE;
        }
        if (Math.abs(clock.instant().getEpochSecond() - sentAt) > props.maxAgeSeconds()) {
            audit.log(null, "CHANNEL_REQUEST_EXPIRED", "CHANNEL", null, ip, "{\"channel\":\"" + code + "\"}");
            throw new ApiException(HttpStatus.UNAUTHORIZED, "REQUEST_EXPIRED",
                    "Missing or too old timestamp (more than " + props.maxAgeSeconds() + " s).");
        }
        if (!HmacSigner.matches(key, timestamp.trim(), body, signature)) {
            audit.log(null, "CHANNEL_SIGNATURE_INVALID", "CHANNEL", null, ip, "{\"channel\":\"" + code + "\"}");
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "Missing or wrong signature.");
        }
        return code;
    }

    @Transactional
    public Receipt receive(String channelCode, IncomingOrder in, String ip) {
        short channelId = repo.channelId(channelCode)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_CHANNEL", "Unknown channel: " + channelCode));
        var known = repo.find(channelId, in.orderNo());
        if (known.isPresent()) {
            return new Receipt(known.get().id(), in.orderNo(), known.get().status(), true, repo.partCount(channelId, in.orderNo()), List.of());
        }
        var branch = repo.branch(in.branchId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_BRANCH", "Unknown branch: " + in.branchId()));
        if (!branch.open()) {
            throw new ApiException(HttpStatus.CONFLICT, "BRANCH_CLOSED", "The branch is closed and takes no orders.");
        }

        // the same product twice in one order becomes one line
        Map<String, Integer> qty = new LinkedHashMap<>();
        in.items().forEach(i -> qty.merge(i.sku().trim().toUpperCase(Locale.ROOT), i.quantity(), Integer::sum));

        Map<String, ChannelOrderRepository.Product> products = repo
                .products(branch.id(), branch.sellerId(), channelId, List.copyOf(qty.keySet())).stream()
                .collect(Collectors.toMap(ChannelOrderRepository.Product::sku, Function.identity()));
        List<String> unknown = qty.keySet().stream().filter(s -> !products.containsKey(s)).toList();
        if (!unknown.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "UNKNOWN_PRODUCT", "Unknown products: " + unknown);
        }

        // a product past its best-before date is never sold: the whole order is refused, nothing is stored (V11 is the 2nd lock)
        List<String> expired = products.values().stream().filter(ChannelOrderRepository.Product::expired)
                .map(ChannelOrderRepository.Product::sku).sorted().toList();
        if (!expired.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PRODUCT_EXPIRED",
                    "Past the best-before date, never sold: " + expired);
        }

        List<String> warnings = new ArrayList<>();
        List<CourierSplit.Item> items = new ArrayList<>();
        for (var e : qty.entrySet()) {
            var p = products.get(e.getKey());
            items.add(new CourierSplit.Item(p.sku(), e.getValue(), p.volumeL()));
            if (p.stock() < e.getValue()) {
                warnings.add("OUT_OF_STOCK:" + p.sku());
            }
            if (p.closedInChannel()) {
                warnings.add("CLOSED_IN_CHANNEL:" + p.sku());
            }
        }

        // more than 20 litres: one row per courier, all with the channel's order number (PD-08, US-46)
        List<CourierSplit.Part> parts = CourierSplit.split(items);
        boolean split = parts.size() > 1;
        String note = in.customerNote() == null || in.customerNote().isBlank() ? null : in.customerNote().trim();
        Long firstId = null;
        for (int k = 0; k < parts.size(); k++) {
            var part = parts.get(k);
            BigDecimal total = part.items().stream()
                    .map(i -> products.get(i.sku()).price().multiply(BigDecimal.valueOf(i.quantity())))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            long id = repo.insertOrder(channelId, in.orderNo(), branch.id(), total, note,
                    split ? k + 1 : null, split && k > 0 ? firstId : null);
            if (firstId == null) {
                firstId = id;
            }
            part.items().forEach(i -> {
                var p = products.get(i.sku());
                repo.insertItem(id, p.id(), i.quantity(), p.price(), p.discountId());
            });
            repo.addReceivedHistory(id);
            audit.log(null, "ORDER_RECEIVED", "ORDER", id, ip, "{\"channel\":\"" + channelCode + "\""
                    + (split ? ",\"part\":" + (k + 1) + ",\"of\":" + parts.size() + ",\"litres\":" + part.volumeL() : "") + "}");
        }
        return new Receipt(firstId, in.orderNo(), "PENDING", false, parts.size(), warnings);
    }

    /** Used when two copies of the same order arrived at the very same moment and the database refused the second. */
    @Transactional(readOnly = true)
    public Receipt existing(String channelCode, String orderNo) {
        short channelId = repo.channelId(channelCode).orElseThrow();
        var known = repo.find(channelId, orderNo).orElseThrow();
        return new Receipt(known.id(), orderNo, known.status(), true, repo.partCount(channelId, orderNo), List.of());
    }
}
