package com.vetispilot.channel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** US-05 and exceptions E1 – E4 of the order process, without a database. */
class ChannelOrderServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-29T10:00:00Z");
    private static final String TS = String.valueOf(NOW.getEpochSecond());
    private static final String KEY = "htgo-test-key-that-is-long-enough-123";
    private static final String BODY = "{\"orderNo\":\"HT-1\"}";

    private final ChannelOrderRepository repo = mock(ChannelOrderRepository.class);
    private final AuditLogger audit = mock(AuditLogger.class);
    private final ChannelOrderService service = new ChannelOrderService(repo,
            new ChannelProperties(Map.of("HTGO", KEY, "GK", ""), 300), audit, Clock.fixed(NOW, ZoneOffset.UTC));

    private static ChannelOrderService.IncomingOrder order(String no, ChannelOrderService.IncomingItem... items) {
        return new ChannelOrderService.IncomingOrder(no, 2L, List.of(items), "  ");
    }

    private static ChannelOrderService.IncomingItem item(String sku, int q) {
        return new ChannelOrderService.IncomingItem(sku, q);
    }

    @BeforeEach
    void setUp() {
        when(repo.channelId("HTGO")).thenReturn(Optional.of((short) 1));
        when(repo.find((short) 1, "HT-1")).thenReturn(Optional.empty());
        when(repo.branch(2L)).thenReturn(Optional.of(new ChannelOrderRepository.Branch(2L, true, 1L)));
        when(repo.insertOrder(anyShort(), anyString(), anyLong(), any(), any(), any(), any())).thenReturn(50L, 51L, 52L);
    }

    // ---------- signature (E1) ----------

    @Test
    void correctlySignedFreshRequestPasses() {
        assertThat(service.verify("htgo", TS, HmacSigner.sign(KEY, TS, BODY), BODY, "ip")).isEqualTo("HTGO");
    }

    @Test
    void wrongSignatureIsRefusedAndLogged() {
        assertThatThrownBy(() -> service.verify("HTGO", TS, "00ff", BODY, "ip"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("INVALID_SIGNATURE"));
        verify(audit).log(isNull(), eq("CHANNEL_SIGNATURE_INVALID"), eq("CHANNEL"), isNull(), eq("ip"), any());
    }

    @Test
    void requestOlderThanFiveMinutesIsRefused() {
        String old = String.valueOf(NOW.getEpochSecond() - 301);
        assertThatThrownBy(() -> service.verify("HTGO", old, HmacSigner.sign(KEY, old, BODY), BODY, "ip"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("REQUEST_EXPIRED"));
    }

    @Test
    void channelWithoutKeyIsUnknown() {
        assertThatThrownBy(() -> service.verify("GK", TS, "x", BODY, "ip"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("UNKNOWN_CHANNEL"));
    }

    // ---------- saving ----------

    @Test
    void anOrderWithAnExpiredProductIsRefusedAsAWhole() {
        when(repo.products(eq(2L), eq(1L), eq((short) 1), any())).thenReturn(List.of(
                new ChannelOrderRepository.Product(7L, "DRY-001", new BigDecimal("1.29"), new BigDecimal("1.05"), 39, false),
                new ChannelOrderRepository.Product(9L, "DRY-003", new BigDecimal("1.29"), new BigDecimal("0.55"), 3, false, null, true)));

        assertThatThrownBy(() -> service.receive("HTGO", order("HT-2", item("DRY-001", 1), item("DRY-003", 1)), "ip"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("PRODUCT_EXPIRED"));
        verify(repo, never()).insertOrder(anyShort(), any(), anyLong(), any(), any(), any(), any());
    }

    @Test
    void newOrderIsSavedAsPendingWithTheCatalogPrice() {
        when(repo.products(eq(2L), eq(1L), eq((short) 1), any())).thenReturn(List.of(
                new ChannelOrderRepository.Product(7L, "DRY-001", new BigDecimal("1.29"), new BigDecimal("1.05"), 39, false)));

        var receipt = service.receive("HTGO", order("HT-1", item("dry-001", 2)), "ip");

        assertThat(receipt.duplicate()).isFalse();
        assertThat(receipt.status()).isEqualTo("PENDING");
        assertThat(receipt.warnings()).isEmpty();
        verify(repo).insertOrder((short) 1, "HT-1", 2L, new BigDecimal("2.58"), null, null, null);   // blank note is not stored, not split
        verify(repo).insertItem(50L, 7L, 2, new BigDecimal("1.29"), null);
        verify(repo).addReceivedHistory(50L);
        verify(audit).log(isNull(), eq("ORDER_RECEIVED"), eq("ORDER"), eq(50L), eq("ip"), any());
    }

    @Test
    void knownOrderNumberGivesTheFirstConfirmationAgain() {
        when(repo.find((short) 1, "HT-1")).thenReturn(Optional.of(new ChannelOrderRepository.Existing(50L, "PICKING")));

        var receipt = service.receive("HTGO", order("HT-1", item("DRY-001", 2)), "ip");

        assertThat(receipt.duplicate()).isTrue();
        assertThat(receipt.status()).isEqualTo("PICKING");
        verify(repo, never()).insertOrder(anyShort(), anyString(), anyLong(), any(), any(), any(), any());
    }

    @Test
    void closedBranchRefusesTheOrder() {
        when(repo.branch(2L)).thenReturn(Optional.of(new ChannelOrderRepository.Branch(2L, false, 1L)));
        assertThatThrownBy(() -> service.receive("HTGO", order("HT-1", item("DRY-001", 1)), "ip"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("BRANCH_CLOSED"));
    }

    @Test
    void unknownProductRefusesTheWholeOrder() {
        when(repo.products(anyLong(), anyLong(), anyShort(), any())).thenReturn(List.of());
        assertThatThrownBy(() -> service.receive("HTGO", order("HT-1", item("NOPE-1", 1)), "ip"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("UNKNOWN_PRODUCT"));
        verify(repo, never()).insertOrder(anyShort(), anyString(), anyLong(), any(), any(), any(), any());
    }

    @Test
    void sameProductTwiceBecomesOneLineAndMissingStockIsFlagged() {
        when(repo.products(anyLong(), anyLong(), anyShort(), any())).thenReturn(List.of(
                new ChannelOrderRepository.Product(9L, "DRY-003", new BigDecimal("1.29"), new BigDecimal("0.55"), 3, false),
                new ChannelOrderRepository.Product(12L, "SNK-001", new BigDecimal("1.79"), new BigDecimal("1.80"), 49, true)));

        var receipt = service.receive("HTGO", order("HT-1", item("DRY-003", 2), item("DRY-003", 2), item("SNK-001", 1)), "ip");

        verify(repo).insertItem(50L, 9L, 4, new BigDecimal("1.29"), null);
        assertThat(receipt.warnings()).containsExactly("OUT_OF_STOCK:DRY-003", "CLOSED_IN_CHANNEL:SNK-001");
    }

    @Test
    void orderOverTwentyLitresIsSavedAsOnePartPerCourier() {
        // HT-10485 of the docs: 36.6 L → part 1 water + chips (19.2 L), part 2 toilet paper, cola, milk (17.4 L)
        when(repo.products(anyLong(), anyLong(), anyShort(), any())).thenReturn(List.of(
                new ChannelOrderRepository.Product(3L, "BEV-003", new BigDecimal("1.99"), new BigDecimal("5.20"), 23, false),
                new ChannelOrderRepository.Product(15L, "HSH-006", new BigDecimal("3.99"), new BigDecimal("9.00"), 110, false),
                new ChannelOrderRepository.Product(4L, "BEV-006", new BigDecimal("1.89"), new BigDecimal("1.05"), 41, false),
                new ChannelOrderRepository.Product(7L, "DRY-001", new BigDecimal("1.29"), new BigDecimal("1.05"), 39, false),
                new ChannelOrderRepository.Product(12L, "SNK-001", new BigDecimal("1.79"), new BigDecimal("1.80"), 49, false)));

        var receipt = service.receive("HTGO", order("HT-1", item("BEV-003", 3), item("HSH-006", 1), item("BEV-006", 4),
                item("DRY-001", 4), item("SNK-001", 2)), "ip");

        assertThat(receipt.parts()).isEqualTo(2);
        assertThat(receipt.orderId()).isEqualTo(50L);
        // part 1: 3 × 1.99 + 2 × 1.79 = 9.55 €; part 2 points to part 1: 3.99 + 4 × 1.89 + 4 × 1.29 = 16.71 €
        verify(repo).insertOrder((short) 1, "HT-1", 2L, new BigDecimal("9.55"), null, 1, null);
        verify(repo).insertOrder((short) 1, "HT-1", 2L, new BigDecimal("16.71"), null, 2, 50L);
        verify(repo).insertItem(50L, 3L, 3, new BigDecimal("1.99"), null);
        verify(repo).insertItem(51L, 15L, 1, new BigDecimal("3.99"), null);
        verify(repo).addReceivedHistory(51L);
    }
}
