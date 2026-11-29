package com.vetispilot.channel;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Splits an order that is too big for one courier (PD-08, US-46; docs/analysis/06-prototype-decisions.md §3).
 * Pure calculation, the same steps as in the prototype:
 * <ol>
 *   <li>up to 20 litres: one part, nothing to do</li>
 *   <li>number of parts = total ÷ 20, rounded up (36.6 L → 2 parts)</li>
 *   <li>a product line stays whole in one part; only a line that alone is over 20 L is cut into courier-sized pieces</li>
 *   <li>pieces go biggest first to the part that carries the least → the litres are shared as evenly as possible;
 *       if a piece fits nowhere, one more part is added and the sharing starts again</li>
 * </ol>
 */
public final class CourierSplit {

    /** What one courier carries at most (open question in the docs: per vehicle later?). */
    public static final BigDecimal CAPACITY_L = new BigDecimal("20");

    private CourierSplit() { }

    /** One order line: quantity and the volume of one unit in litres (packaging included). */
    public record Item(String sku, int quantity, BigDecimal unitVolumeL) {
        BigDecimal volume() { return unitVolumeL.multiply(BigDecimal.valueOf(quantity)); }
    }

    /** One part for one courier: its lines (in the order they were added) and its litres. */
    public record Part(List<Item> items, BigDecimal volumeL) { }

    public static BigDecimal totalVolume(List<Item> lines) {
        return lines.stream().map(Item::volume).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public static List<Part> split(List<Item> lines) {
        BigDecimal total = totalVolume(lines);
        if (total.compareTo(CAPACITY_L) <= 0) {
            return List.of(new Part(List.copyOf(lines), total));
        }
        // pieces: a line stays whole unless it alone does not fit into one courier
        List<Item> pieces = new ArrayList<>();
        for (Item l : lines) {
            int perCourier = Math.max(1, CAPACITY_L.divide(l.unitVolumeL(), 0, RoundingMode.FLOOR).intValue());
            int left = l.quantity();
            while (left > 0) {
                int q = Math.min(perCourier, left);
                pieces.add(new Item(l.sku(), q, l.unitVolumeL()));
                left -= q;
            }
        }
        pieces.sort(Comparator.comparing(Item::volume).reversed());   // stable: equal pieces keep the order line order

        int n = total.divide(CAPACITY_L, 0, RoundingMode.CEILING).intValue();
        while (true) {
            List<Bin> bins = new ArrayList<>();
            for (int k = 0; k < n; k++) {
                bins.add(new Bin());
            }
            boolean allFit = true;
            for (Item piece : pieces) {
                Bin lightest = null;
                for (Bin b : bins) {
                    boolean fits = b.volume.add(piece.volume()).compareTo(CAPACITY_L) <= 0;
                    if (fits && (lightest == null || b.volume.compareTo(lightest.volume) < 0)) {
                        lightest = b;
                    }
                }
                if (lightest == null) {
                    allFit = false;
                    break;
                }
                lightest.add(piece);
            }
            if (allFit) {
                return bins.stream().map(Bin::toPart).toList();
            }
            n++;
        }
    }

    /** A part while it is being filled. */
    private static final class Bin {
        BigDecimal volume = BigDecimal.ZERO;
        final Map<String, Integer> quantity = new LinkedHashMap<>();
        final Map<String, BigDecimal> unitVolume = new LinkedHashMap<>();

        void add(Item piece) {
            volume = volume.add(piece.volume());
            quantity.merge(piece.sku(), piece.quantity(), Integer::sum);
            unitVolume.putIfAbsent(piece.sku(), piece.unitVolumeL());
        }

        Part toPart() {
            List<Item> items = new ArrayList<>();
            quantity.forEach((sku, q) -> items.add(new Item(sku, q, unitVolume.get(sku))));
            return new Part(items, volume);
        }
    }
}
