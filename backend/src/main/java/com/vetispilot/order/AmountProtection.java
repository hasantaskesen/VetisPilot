package com.vetispilot.order;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Protection against wrong amounts when an order is marked ready (PD-06, PD-07, US-44, US-45;
 * docs/analysis/06-prototype-decisions.md §2). Pure calculation, no database – like a sheet of Excel formulas.
 *
 * <ul>
 *   <li>a weighed line must stay within ±10 % of the ordered weight (1 kg ordered → 0.90 – 1.10 kg)</li>
 *   <li>the products total may be at most +15 % of the ordered value – a hard limit, even with the customer's yes</li>
 *   <li>more than −15 % or a missing product needs a logged call and the customer's approval</li>
 * </ul>
 * Example: 15 kg of bananas typed instead of 1 kg → the weight is out of range and the total far above +15 %.
 */
public final class AmountProtection {

    public static final BigDecimal WEIGHT_TOLERANCE = new BigDecimal("0.10");
    public static final BigDecimal CAP_UP = new BigDecimal("0.15");
    public static final BigDecimal WARN_DOWN = new BigDecimal("0.15");

    private AmountProtection() { }

    /**
     * One order line as picked.
     *
     * @param unitPrice price at order time (US-14); for a weighed product the price of {@code nominalKg}
     * @param nominalKg null for products sold by piece, e.g. 1.000 for bananas sold per kg
     * @param weightKg  weighed amount, only for weighed products that were picked
     */
    public record Line(String sku, int ordered, BigDecimal unitPrice, BigDecimal nominalKg, int picked, BigDecimal weightKg) {
        boolean weighed() { return nominalKg != null; }
    }

    public enum WeightState { NONE, OK, MISSING, OUT_OF_RANGE }

    public record LineResult(Line line, BigDecimal orderedAmount, BigDecimal finalAmount, WeightState weight,
                             BigDecimal minKg, BigDecimal maxKg) { }

    /**
     * @param needsApproval a product is missing or the total dropped by more than 15 %
     */
    public record Result(List<LineResult> lines, BigDecimal ordered, BigDecimal productsFinal, BigDecimal max,
                         BigDecimal low, boolean over, boolean needsApproval) {

        public boolean weightProblem() {
            return lines.stream().anyMatch(l -> l.weight() == WeightState.MISSING || l.weight() == WeightState.OUT_OF_RANGE);
        }
    }

    public static Result check(List<Line> lines) {
        List<LineResult> results = new ArrayList<>();
        BigDecimal ordered = BigDecimal.ZERO;
        BigDecimal fin = BigDecimal.ZERO;
        boolean missing = false;
        for (Line l : lines) {
            BigDecimal orderedAmount = money(l.unitPrice().multiply(BigDecimal.valueOf(l.ordered())));
            BigDecimal finalAmount;
            WeightState state = WeightState.NONE;
            BigDecimal minKg = null;
            BigDecimal maxKg = null;
            if (l.weighed()) {
                BigDecimal expected = l.nominalKg().multiply(BigDecimal.valueOf(l.ordered()));
                minKg = money(expected.multiply(BigDecimal.ONE.subtract(WEIGHT_TOLERANCE)));
                maxKg = money(expected.multiply(BigDecimal.ONE.add(WEIGHT_TOLERANCE)));
                if (l.picked() > 0) {
                    if (l.weightKg() == null) {
                        state = WeightState.MISSING;
                    } else {
                        state = l.weightKg().compareTo(minKg) < 0 || l.weightKg().compareTo(maxKg) > 0
                                ? WeightState.OUT_OF_RANGE : WeightState.OK;
                    }
                }
            }
            if (l.weighed() && l.picked() > 0 && l.weightKg() != null) {
                // price per kg × weighed kg, e.g. 1.69 € per 1 kg × 1.08 kg = 1.83 €
                finalAmount = money(l.unitPrice().multiply(l.weightKg()).divide(l.nominalKg(), 6, RoundingMode.HALF_UP));
            } else {
                finalAmount = money(l.unitPrice().multiply(BigDecimal.valueOf(l.picked())));
            }
            missing |= l.picked() < l.ordered();
            ordered = ordered.add(orderedAmount);
            fin = fin.add(finalAmount);
            results.add(new LineResult(l, orderedAmount, finalAmount, state, minKg, maxKg));
        }
        BigDecimal max = money(ordered.multiply(BigDecimal.ONE.add(CAP_UP)));
        BigDecimal low = money(ordered.multiply(BigDecimal.ONE.subtract(WARN_DOWN)));
        boolean over = fin.compareTo(max) > 0;
        boolean needsApproval = missing || fin.compareTo(low) < 0;
        return new Result(results, ordered, fin, max, low, over, needsApproval);
    }

    static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
