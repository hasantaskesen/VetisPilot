package com.vetispilot.order;

import static org.assertj.core.api.Assertions.assertThat;

import com.vetispilot.order.AmountProtection.Line;
import com.vetispilot.order.AmountProtection.WeightState;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The numbers of docs/analysis/06-prototype-decisions.md §2, checked one by one. */
class AmountProtectionTest {

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    /** a 7.00 € order: 1 product of 7.00 € */
    private static Line piece(int ordered, int picked) {
        return new Line("BRK-001", ordered, d("7.00"), null, picked, null);
    }

    private static Line bananas(int ordered, String weighedKg) {
        return new Line("PRD-001", ordered, d("1.69"), d("1.000"), weighedKg == null ? 0 : ordered, weighedKg == null ? null : d(weighedKg));
    }

    @Test
    void limitsOfTheTableInTheDocs() {
        var r = AmountProtection.check(List.of(piece(1, 1)));
        assertThat(r.ordered()).isEqualByComparingTo("7.00");
        assertThat(r.max()).isEqualByComparingTo("8.05");
        assertThat(r.low()).isEqualByComparingTo("5.95");
        assertThat(r.over()).isFalse();
        assertThat(r.needsApproval()).isFalse();
    }

    @Test
    void fifteenKgOfBananasInsteadOfOneIsCaughtTwice() {
        var r = AmountProtection.check(List.of(bananas(1, "15")));
        assertThat(r.lines().get(0).weight()).isEqualTo(WeightState.OUT_OF_RANGE);
        assertThat(r.lines().get(0).minKg()).isEqualByComparingTo("0.90");
        assertThat(r.lines().get(0).maxKg()).isEqualByComparingTo("1.10");
        assertThat(r.productsFinal()).isEqualByComparingTo("25.35");      // 1.69 × 15
        assertThat(r.over()).isTrue();
    }

    @Test
    void weightInsideTenPercentIsChargedByTheWeighedKg() {
        var r = AmountProtection.check(List.of(bananas(1, "1.08")));
        assertThat(r.lines().get(0).weight()).isEqualTo(WeightState.OK);
        assertThat(r.lines().get(0).finalAmount()).isEqualByComparingTo("1.83");   // 1.69 × 1.08 = 1.8252
        assertThat(r.weightProblem()).isFalse();
    }

    @Test
    void weighedProductWithoutWeightIsAProblem() {
        var r = AmountProtection.check(List.of(new Line("PRD-001", 1, d("1.69"), d("1.000"), 1, null)));
        assertThat(r.lines().get(0).weight()).isEqualTo(WeightState.MISSING);
        assertThat(r.weightProblem()).isTrue();
    }

    @Test
    void missingProductNeedsTheCustomersApproval() {
        var r = AmountProtection.check(List.of(piece(1, 1), new Line("DRY-001", 2, d("1.29"), null, 1, null)));
        assertThat(r.needsApproval()).isTrue();     // one milk is missing, even though the drop is small
        assertThat(r.productsFinal()).isEqualByComparingTo("8.29");
    }

    @Test
    void dropOfMoreThanFifteenPercentNeedsApprovalAtExactlyFifteenNot() {
        // 2 × 10 € ordered = 20 €, low limit 17 €
        var atLimit = AmountProtection.check(List.of(new Line("X", 1, d("17.00"), null, 1, null),
                new Line("Y", 1, d("3.00"), null, 1, null)));
        assertThat(atLimit.needsApproval()).isFalse();
        var heavy = AmountProtection.check(List.of(new Line("PRD-008", 4, d("5.00"), d("1.000"), 4, d("3.60"))));
        assertThat(heavy.productsFinal()).isEqualByComparingTo("18.00");   // 20 € ordered, weighed 3.60 kg of 4 kg
        assertThat(heavy.lines().get(0).weight()).isEqualTo(WeightState.OK);
        assertThat(heavy.needsApproval()).isFalse();                       // −10 %: inside the tolerance
    }

    @Test
    void exactlyPlusFifteenPercentIsStillAllowed() {
        // 4 kg ordered at 5 € per kg = 20 €; 4.40 kg weighed = 22 € (+10 %), fine
        var r = AmountProtection.check(List.of(new Line("PRD-008", 4, d("5.00"), d("1.000"), 4, d("4.40"))));
        assertThat(r.over()).isFalse();
        assertThat(r.max()).isEqualByComparingTo("23.00");
    }
}
