package com.vetispilot.product;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/**
 * One line of the product list (screen S-06 / S-19) as the panel gets it.
 *
 * @param name      product name in en, de and tr – the panel shows the user's language
 * @param size      size text in en, de and tr ("4 pcs" / "4 Stk." / "4 adet")
 * @param weightKg  only for products sold by weight (price per this weight)
 * @param daysLeft  days until the best-before date in the branch (null if unknown)
 * @param onSale    per channel code: can customers of this channel buy it right now? (stock > 0 and not closed)
 */
public record ProductView(
        String sku,
        String barcode,
        String brand,
        String category,
        Map<String, String> name,
        Map<String, String> size,
        BigDecimal price,
        String soldBy,
        BigDecimal weightKg,
        BigDecimal volumeL,
        int stock,
        LocalDate bestBefore,
        Integer daysLeft,
        Map<String, Boolean> onSale) {
}
