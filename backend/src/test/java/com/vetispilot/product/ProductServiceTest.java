package com.vetispilot.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Rules of the product list and the sale status per channel, without a database (US-40, PD-02). */
class ProductServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-29T09:00:00Z"), ZoneOffset.UTC);

    private final ProductRepository repo = mock(ProductRepository.class);
    private final AuditLogger audit = mock(AuditLogger.class);
    private final ProductService service = new ProductService(repo, audit, CLOCK);

    private static ProductRepository.Row row(long id, String sku, int stock, LocalDate bestBefore) {
        return new ProductRepository.Row(id, sku, "2000000000015", "Milvara", "DRY", "Milk", "Milch", "Süt",
                "1 L", "1 L", "1 L", new BigDecimal("1.29"), "PIECE", null, new BigDecimal("1.05"), stock, bestBefore);
    }

    @BeforeEach
    void setUp() {
        when(repo.channelCodes()).thenReturn(List.of("HTGO", "GK"));
        when(repo.closedChannels(1L)).thenReturn(Map.of());
        when(repo.channelId("GK")).thenReturn(Optional.of((short) 2));
        when(repo.channelId("HTGO")).thenReturn(Optional.of((short) 1));
    }

    @Test
    void inStockAndNotClosedMeansOnSaleInEveryChannel() {
        var v = ProductService.toView(row(1, "DRY-001", 39, TODAY.plusDays(2)), List.of("HTGO", "GK"), Set.of(), TODAY);
        assertThat(v.onSale()).containsExactly(Map.entry("HTGO", true), Map.entry("GK", true));
        assertThat(v.daysLeft()).isEqualTo(2);
        assertThat(v.name()).containsEntry("tr", "Süt");
    }

    @Test
    void closedChannelIsNotOnSaleButTheOtherIs() {
        var v = ProductService.toView(row(1, "FRZ-004", 46, null), List.of("HTGO", "GK"), Set.of("GK"), TODAY);
        assertThat(v.onSale()).containsEntry("HTGO", true).containsEntry("GK", false);
        assertThat(v.daysLeft()).isNull();
    }

    @Test
    void noStockMeansClosedEverywhere() {
        var v = ProductService.toView(row(1, "DRY-003", 0, TODAY), List.of("HTGO", "GK"), Set.of(), TODAY);
        assertThat(v.onSale()).containsEntry("HTGO", false).containsEntry("GK", false);
    }

    @Test
    void emptySearchAndCategoryAreIgnoredAndCategoryIsUpperCase() {
        when(repo.list(1L, null, "DRY")).thenReturn(List.of(row(1, "DRY-001", 39, null)));
        assertThat(service.list(1L, "  ", "dry")).hasSize(1);
    }

    @Test
    void closingTheSaleIsSavedAndLogged() {
        when(repo.findBySku(1L, "FRZ-004")).thenReturn(Optional.of(row(16, "FRZ-004", 46, null)));
        when(repo.list(1L, null, null)).thenReturn(List.of(row(16, "FRZ-004", 46, null)));

        service.setSale(7L, 1L, "FRZ-004", "gk", false, "ip");

        verify(repo).saveSaleStatus(1L, 16L, (short) 2, false, 7L);
        verify(audit).log(eq(7L), eq("PRODUCT_SALE_CLOSED"), eq("PRODUCT"), eq(16L), eq("ip"), any());
    }

    @Test
    void productWithoutStockCannotBeOpened() {
        when(repo.findBySku(1L, "DRY-003")).thenReturn(Optional.of(row(9, "DRY-003", 0, null)));

        assertThatThrownBy(() -> service.setSale(7L, 1L, "DRY-003", "HTGO", true, "ip"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("OUT_OF_STOCK"));
        verify(repo, never()).saveSaleStatus(anyLong(), anyLong(), anyShort(), anyBoolean(), anyLong());
    }

    @Test
    void unknownChannelAndUnknownProductGive404() {
        when(repo.channelId("XYZ")).thenReturn(Optional.empty());
        when(repo.findBySku(1L, "NOPE")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.setSale(7L, 1L, "DRY-001", "XYZ", false, "ip"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("UNKNOWN_CHANNEL"));
        assertThatThrownBy(() -> service.setSale(7L, 1L, "NOPE", "GK", false, "ip"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("UNKNOWN_PRODUCT"));
    }
}
