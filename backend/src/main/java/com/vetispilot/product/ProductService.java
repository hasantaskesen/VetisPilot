package com.vetispilot.product;

import com.vetispilot.audit.AuditLogger;
import com.vetispilot.common.ApiException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Product list and sale status per channel (US-40, PD-02).
 * Rules:
 * <ul>
 *   <li>a product can be bought in a channel only if it is in stock AND the branch did not close it there</li>
 *   <li>a product without stock cannot be opened for sale</li>
 *   <li>every open / close is written to the audit log</li>
 * </ul>
 */
@Service
public class ProductService {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private final ProductRepository repo;
    private final AuditLogger audit;
    private final Clock clock;

    public ProductService(ProductRepository repo, AuditLogger audit, Clock clock) {
        this.repo = repo;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<ProductView> list(long branchId, String q, String category) {
        String query = q == null || q.isBlank() ? null : q.trim();
        String cat = category == null || category.isBlank() ? null : category.trim().toUpperCase(Locale.ROOT);
        List<String> channels = repo.channelCodes();
        Map<Long, Set<String>> closed = repo.closedChannels(branchId);
        LocalDate today = LocalDate.now(clock.withZone(BERLIN));
        return repo.list(branchId, query, cat).stream()
                .map(r -> toView(r, channels, closed.getOrDefault(r.id(), Set.of()), today))
                .toList();
    }

    @Transactional
    public ProductView setSale(long userId, long branchId, String sku, String channelCode, boolean onSale, String ip) {
        String code = channelCode.trim().toUpperCase(Locale.ROOT);
        short channelId = repo.channelId(code)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_CHANNEL", "Unknown channel: " + code));
        ProductRepository.Row row = repo.findBySku(branchId, sku)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_PRODUCT", "Unknown product: " + sku));
        if (onSale && row.stock() <= 0) {
            throw new ApiException(HttpStatus.CONFLICT, "OUT_OF_STOCK",
                    "The product is out of stock and cannot be opened for sale.");
        }
        if (onSale && expired(row, LocalDate.now(clock.withZone(BERLIN)))) {
            throw new ApiException(HttpStatus.CONFLICT, "PRODUCT_EXPIRED",
                    "The best-before date has passed – the product is never sold.");
        }
        repo.saveSaleStatus(branchId, row.id(), channelId, onSale, userId);
        audit.log(userId, onSale ? "PRODUCT_SALE_OPENED" : "PRODUCT_SALE_CLOSED", "PRODUCT", row.id(), ip,
                "{\"channel\":\"" + code + "\",\"branchId\":" + branchId + "}");
        return list(branchId, null, null).stream().filter(v -> v.sku().equals(row.sku())).findFirst().orElseThrow();
    }

    static ProductView toView(ProductRepository.Row r, List<String> channels, Set<String> closedIn, LocalDate today) {
        Map<String, Boolean> onSale = new LinkedHashMap<>();
        for (String ch : channels) {
            onSale.put(ch, r.stock() > 0 && !closedIn.contains(ch) && !expired(r, today));
        }
        Integer daysLeft = r.bestBefore() == null ? null : (int) ChronoUnit.DAYS.between(today, r.bestBefore());
        return new ProductView(r.sku(), r.barcode(), r.brand(), r.category(),
                Map.of("en", r.nameEn(), "de", r.nameDe(), "tr", r.nameTr()),
                Map.of("en", r.sizeEn(), "de", r.sizeDe(), "tr", r.sizeTr()),
                r.price(), r.soldBy(), r.weightKg(), r.volumeL(), r.stock(), r.bestBefore(), daysLeft, onSale);
    }

    /** Past the best-before date (the day itself still counts as sellable). */
    static boolean expired(ProductRepository.Row r, LocalDate today) {
        return r.bestBefore() != null && r.bestBefore().isBefore(today);
    }
}
