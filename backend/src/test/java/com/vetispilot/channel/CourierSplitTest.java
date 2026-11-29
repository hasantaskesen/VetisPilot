package com.vetispilot.channel;

import static org.assertj.core.api.Assertions.assertThat;

import com.vetispilot.channel.CourierSplit.Item;
import com.vetispilot.channel.CourierSplit.Part;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** The examples of docs/analysis/06-prototype-decisions.md §3 and the edge cases of the split. */
class CourierSplitTest {

    private static Item item(String sku, int q, String litres) {
        return new Item(sku, q, new BigDecimal(litres));
    }

    private static Map<String, Integer> lines(Part p) {
        return p.items().stream().collect(Collectors.toMap(Item::sku, Item::quantity));
    }

    @Test
    void upToTwentyLitresStaysOnePart() {
        var parts = CourierSplit.split(List.of(item("BEV-003", 3, "5.20"), item("SNK-001", 2, "1.80")));   // 19.2 L
        assertThat(parts).hasSize(1);
        assertThat(parts.get(0).volumeL()).isEqualByComparingTo("19.20");
    }

    @Test
    void exampleHt10485FromTheDocs() {
        // 3× water 5 L, toilet paper, 4× cola, 4× milk, 2× chips = 36.6 L
        var parts = CourierSplit.split(List.of(item("BEV-003", 3, "5.20"), item("HSH-006", 1, "9.00"),
                item("BEV-006", 4, "1.05"), item("DRY-001", 4, "1.05"), item("SNK-001", 2, "1.80")));

        assertThat(parts).hasSize(2);
        assertThat(lines(parts.get(0))).isEqualTo(Map.of("BEV-003", 3, "SNK-001", 2));
        assertThat(parts.get(0).volumeL()).isEqualByComparingTo("19.20");
        assertThat(lines(parts.get(1))).isEqualTo(Map.of("HSH-006", 1, "BEV-006", 4, "DRY-001", 4));
        assertThat(parts.get(1).volumeL()).isEqualByComparingTo("17.40");
    }

    @Test
    void exampleGk55124FromTheDocs() {
        // 2× water 5 L, toilet paper, 6× orange juice, 4× milk, 2× tomatoes = 32.3 L
        var parts = CourierSplit.split(List.of(item("BEV-003", 2, "5.20"), item("HSH-006", 1, "9.00"),
                item("BEV-009", 6, "1.05"), item("DRY-002", 4, "1.05"), item("PRD-008", 2, "1.20")));

        assertThat(parts).hasSize(2);
        assertThat(parts.get(0).volumeL()).isEqualByComparingTo("17.00");
        assertThat(lines(parts.get(0))).isEqualTo(Map.of("BEV-003", 2, "DRY-002", 4, "PRD-008", 2));
        assertThat(parts.get(1).volumeL()).isEqualByComparingTo("15.30");
        assertThat(lines(parts.get(1))).isEqualTo(Map.of("HSH-006", 1, "BEV-009", 6));
    }

    @Test
    void aLineThatAloneIsTooBigIsCutIntoCourierSizedPieces() {
        // 10× water 5 L = 52 L: 3 bottles (15.6 L) fit into one courier → 4 parts, nothing lost
        var parts = CourierSplit.split(List.of(item("BEV-003", 10, "5.20")));
        assertThat(parts).hasSize(4);
        assertThat(parts.stream().mapToInt(p -> p.items().get(0).quantity()).sum()).isEqualTo(10);
        assertThat(parts).allSatisfy(p -> assertThat(p.volumeL()).isLessThanOrEqualTo(CourierSplit.CAPACITY_L));
    }

    @Test
    void noPartIsEverOverTwentyLitresAndNothingGetsLost() {
        var in = List.of(item("HSH-006", 3, "9.00"), item("BEV-003", 2, "5.20"), item("SNK-001", 5, "1.80"));   // 46.4 L
        var parts = CourierSplit.split(in);
        assertThat(parts).allSatisfy(p -> assertThat(p.volumeL()).isLessThanOrEqualTo(CourierSplit.CAPACITY_L));
        int total = parts.stream().flatMap(p -> p.items().stream()).mapToInt(Item::quantity).sum();
        assertThat(total).isEqualTo(10);
        assertThat(parts.stream().map(Part::volumeL).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("46.40");
    }
}
