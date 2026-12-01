package com.vetispilot.discount;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vetispilot.audit.AuditLogger;
import com.vetispilot.common.ApiException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DiscountServiceTest {

    private final DiscountRepository repo = mock(DiscountRepository.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC);
    private final DiscountService service = new DiscountService(repo, mock(AuditLogger.class), clock);

    private static final DiscountRepository.View VIEW = new DiscountRepository.View(30L, "HTGO", "BEST_BEFORE", null,
            "PERCENT", new BigDecimal("30"), Instant.now(), Instant.now().plusSeconds(3600), null, true, "Nadia Brenner",
            List.of("BAK-003"));

    @BeforeEach
    void setUp() {
        when(repo.channelId("HTGO")).thenReturn(Optional.of((short) 1));
        when(repo.sellerOf(1L)).thenReturn(1L);
        when(repo.find(1L, 30L)).thenReturn(Optional.of(VIEW));
        when(repo.insert(anyLong(), anyShort(), any(), any(), any(), any(), any(), anyLong())).thenReturn(30L);
    }

    private static DiscountService.CreateRequest req(String type, String value, Integer minutes) {
        return new DiscountService.CreateRequest("htgo", "BEST_BEFORE", null, null, type, new BigDecimal(value), minutes);
    }

    @Test
    void moreThanSeventyPercentIsRefused() {
        assertThatThrownBy(() -> service.create(5L, 1L, req("PERCENT", "75", 60), "ip"))
                .isInstanceOf(ApiException.class).hasMessageContaining("70");
        verify(repo, never()).insert(anyLong(), anyShort(), any(), any(), any(), any(), any(), anyLong());
    }

    @Test
    void durationMustBeAtLeastOneMinute() {
        assertThatThrownBy(() -> service.create(5L, 1L, req("PERCENT", "20", 0), "ip"))
                .isInstanceOf(ApiException.class).hasMessageContaining("minute");
    }

    @Test
    void productsAlreadyInARunningDiscountAreLeftOut() {
        when(repo.candidates(eq(1L), eq(1L), eq("BEST_BEFORE"), any(), anyList(), any())).thenReturn(List.of(
                new DiscountRepository.Candidate(9L, "BAK-003"), new DiscountRepository.Candidate(11L, "DRY-001")));
        when(repo.busy(1L, (short) 1, List.of(9L, 11L))).thenReturn(Set.of(11L));

        var created = service.create(5L, 1L, req("PERCENT", "30", 120), "ip");

        assertThat(created.skipped()).containsExactly("DRY-001");
        verify(repo).lock(1L, (short) 1);
        verify(repo).insertProduct(30L, 9L);
        verify(repo, never()).insertProduct(30L, 11L);
    }

    @Test
    void whenEveryProductIsBusyNothingStarts() {
        when(repo.candidates(eq(1L), eq(1L), any(), any(), anyList(), any()))
                .thenReturn(List.of(new DiscountRepository.Candidate(11L, "DRY-001")));
        when(repo.busy(1L, (short) 1, List.of(11L))).thenReturn(Set.of(11L));

        assertThatThrownBy(() -> service.create(5L, 1L, req("AMOUNT", "0.50", 60), "ip"))
                .isInstanceOf(ApiException.class).hasMessageContaining("already");
        verify(repo, never()).insert(anyLong(), anyShort(), any(), any(), any(), any(), any(), anyLong());
    }

    @Test
    void noMatchingProductInStockIsRefused() {
        when(repo.candidates(eq(1L), eq(1L), any(), any(), anyList(), any())).thenReturn(List.of());
        assertThatThrownBy(() -> service.create(5L, 1L, req("PERCENT", "10", 60), "ip"))
                .isInstanceOf(ApiException.class).hasMessageContaining("No product");
    }

    @Test
    void anEndedDiscountCannotBeStopped() {
        var ended = new DiscountRepository.View(31L, "HTGO", "ALL", null, "PERCENT", BigDecimal.TEN, Instant.now(),
                Instant.now(), null, false, "Nadia Brenner", List.of());
        when(repo.find(1L, 31L)).thenReturn(Optional.of(ended));
        assertThatThrownBy(() -> service.stop(5L, 1L, 31L, "ip")).isInstanceOf(ApiException.class).hasMessageContaining("ended");
    }

    @Test
    void priceRulesMatchThePanel() {
        assertThat(DiscountService.discountedPrice(new BigDecimal("1.29"), "PERCENT", new BigDecimal("30")))
                .isEqualByComparingTo("0.90");                               // whole milk example of PD-18
        assertThat(DiscountService.discountedPrice(new BigDecimal("1.29"), "AMOUNT", new BigDecimal("5")))
                .isEqualByComparingTo("0.39");                               // never more than 70 % off
        assertThat(DiscountService.discountedPrice(new BigDecimal("0.02"), "PERCENT", new BigDecimal("70")))
                .isEqualByComparingTo("0.01");                               // never below 1 cent
    }
}
