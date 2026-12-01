package com.vetispilot.discount;

import com.vetispilot.audit.AuditLogger;
import com.vetispilot.common.ApiException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Time-limited discounts per channel (PD-18, US-54).
 *
 * <p>Rules: at most 70 % (also a CHECK in the database), a price never below €0.01 (when the price is calculated,
 * see {@link #discountedPrice}), one running discount per product and channel – a product already in one is
 * left out of a new discount and listed in {@code skipped} (also a trigger in the database, V8). The products are
 * fixed when the discount starts. Orders store the discounted price (US-14), so stopping never changes them.</p>
 */
@Service
public class DiscountService {

    public static final List<String> SCOPES = List.of("ALL", "CATEGORY", "PRODUCTS", "BEST_BEFORE");
    public static final List<String> TYPES = List.of("PERCENT", "AMOUNT");
    public static final BigDecimal MAX_PERCENT = new BigDecimal("70");
    public static final long MAX_MINUTES = Duration.ofDays(84).toMinutes();   // 12 weeks
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    public record CreateRequest(String channel, String scope, String category, List<String> skus, String type,
                                BigDecimal value, Integer minutes) { }

    public record Created(DiscountRepository.View discount, List<String> skipped) { }

    private final DiscountRepository repo;
    private final AuditLogger audit;
    private final Clock clock;

    public DiscountService(DiscountRepository repo, AuditLogger audit, Clock clock) {
        this.repo = repo;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<DiscountRepository.View> list(long branchId, String channel) {
        return repo.list(branchId, code(channel));
    }

    @Transactional
    public Created create(long userId, long branchId, CreateRequest in, String ip) {
        String channel = code(in.channel());
        short channelId = repo.channelId(channel)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_CHANNEL", "Unknown channel: " + channel));
        String scope = code(in.scope());
        String type = code(in.type());
        if (!SCOPES.contains(scope)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_SCOPE", "Scopes: " + SCOPES);
        }
        if (!TYPES.contains(type)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_TYPE", "Types: " + TYPES);
        }
        BigDecimal value = in.value();
        if (value == null || value.signum() <= 0 || value.scale() > 2
                || ("PERCENT".equals(type) && value.compareTo(MAX_PERCENT) > 0)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_VALUE", "More than 0, at most 70 % (two decimals).");
        }
        if (in.minutes() == null || in.minutes() < 1 || in.minutes() > MAX_MINUTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DURATION", "From 1 minute to 12 weeks.");
        }
        Short categoryId = null;
        if ("CATEGORY".equals(scope)) {
            String cat = code(in.category());
            categoryId = repo.categoryId(cat)
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_CATEGORY", "Unknown category: " + cat));
        }
        List<String> skus = in.skus() == null ? List.of() : in.skus().stream().map(DiscountService::code).distinct().toList();
        if ("PRODUCTS".equals(scope) && skus.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "NO_PRODUCTS_CHOSEN", "Choose at least one product.");
        }

        repo.lock(branchId, channelId);   // one at a time per branch and channel, so the busy check below stays true
        var candidates = repo.candidates(branchId, repo.sellerOf(branchId), scope, categoryId, skus,
                LocalDate.now(clock.withZone(BERLIN)));
        if (candidates.isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "NO_PRODUCTS", "No product in stock matches this choice.");
        }
        Set<Long> busy = repo.busy(branchId, channelId, candidates.stream().map(DiscountRepository.Candidate::id).toList());
        var targets = candidates.stream().filter(c -> !busy.contains(c.id())).toList();
        if (targets.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "ALL_IN_DISCOUNT", "Every matching product is already in a running discount.");
        }
        long id;
        try {
            id = repo.insert(branchId, channelId, scope, categoryId, type, value,
                    clock.instant().plus(Duration.ofMinutes(in.minutes())), userId);
            targets.forEach(c -> repo.insertProduct(id, c.id()));
        } catch (DataAccessException e) {
            if (String.valueOf(e.getMessage()).contains("DISCOUNT_OVERLAP")) {
                throw new ApiException(HttpStatus.CONFLICT, "ALL_IN_DISCOUNT", "A product joined another discount meanwhile.");
            }
            throw e;
        }
        List<String> skipped = candidates.stream().filter(c -> busy.contains(c.id())).map(DiscountRepository.Candidate::sku).toList();
        audit.log(userId, "DISCOUNT_STARTED", "DISCOUNT", id, ip, "{\"channel\":\"" + channel + "\",\"scope\":\"" + scope
                + "\",\"type\":\"" + type + "\",\"value\":" + value.toPlainString() + ",\"minutes\":" + in.minutes()
                + ",\"products\":" + targets.size() + "}");
        return new Created(repo.find(branchId, id).orElseThrow(), skipped);
    }

    @Transactional
    public DiscountRepository.View stop(long userId, long branchId, long id, String ip) {
        var d = repo.find(branchId, id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "DISCOUNT_NOT_FOUND", "No such discount in this branch."));
        if (!d.running() || repo.stop(branchId, id) == 0) {
            throw new ApiException(HttpStatus.CONFLICT, "NOT_RUNNING", "This discount has already ended.");
        }
        audit.log(userId, "DISCOUNT_STOPPED", "DISCOUNT", id, ip);
        return repo.find(branchId, id).orElseThrow();
    }

    /** The price after a discount: at most 70 % off and never below €0.01 (same formula as the panel). */
    public static BigDecimal discountedPrice(BigDecimal price, String type, BigDecimal value) {
        BigDecimal floor = price.multiply(new BigDecimal("0.30"));
        BigDecimal v = "PERCENT".equals(type)
                ? price.multiply(BigDecimal.ONE.subtract(value.min(MAX_PERCENT).movePointLeft(2)))
                : price.subtract(value);
        return v.max(floor).setScale(2, java.math.RoundingMode.HALF_UP).max(new BigDecimal("0.01"));
    }

    private static String code(String s) {
        return s == null ? "" : s.trim().toUpperCase(Locale.ROOT);
    }
}
