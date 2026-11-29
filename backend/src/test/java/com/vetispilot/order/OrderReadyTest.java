package com.vetispilot.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** "Ready" and calls in the service: status, lines, amount protection, call and approval rule, what is saved. */
class OrderReadyTest {

    private static final Instant NOW = Instant.parse("2026-11-29T10:00:00Z");

    private final OrderRepository repo = mock(OrderRepository.class);
    private final AuditLogger audit = mock(AuditLogger.class);
    private final OrderService service = new OrderService(repo, audit, Clock.fixed(NOW, ZoneOffset.UTC));

    private static OrderRepository.Head head(String status) {
        return new OrderRepository.Head(5L, "HT-1", null, "HTGO", status, NOW, null, new BigDecimal("4.27"), null, null, null);
    }

    private static OrderService.PickedLine line(String sku, int picked, String kg) {
        return new OrderService.PickedLine(sku, picked, kg == null ? null : new BigDecimal(kg));
    }

    private static OrderService.ReadyRequest ready(int bags, boolean ok, OrderService.PickedLine... lines) {
        return new OrderService.ReadyRequest(bags, List.of(lines), ok);
    }

    @BeforeEach
    void setUp() {
        when(repo.head(1L, 5L)).thenReturn(Optional.of(head("PICKING")));
        // 2 × milk 1.29 € and 1 kg bananas 1.69 € = 4.27 €
        when(repo.pickLines(5L)).thenReturn(List.of(
                new OrderRepository.PickLine(100L, "DRY-001", 2, new BigDecimal("1.29"), null),
                new OrderRepository.PickLine(101L, "PRD-001", 1, new BigDecimal("1.69"), new BigDecimal("1.000"))));
        when(repo.bagFee(1L)).thenReturn(new BigDecimal("0.25"));
        when(repo.markReady(anyLong(), anyLong(), anyInt(), any(), any(), any())).thenReturn(1);
    }

    private void refused(OrderService.ReadyRequest r, String code) {
        assertThatThrownBy(() -> service.markReady(7L, 1L, 5L, r, "ip"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo(code));
        verify(repo, never()).markReady(anyLong(), anyLong(), anyInt(), any(), any(), any());
    }

    @Test
    void everythingPickedSavesLinesBagsAndFinalAmount() {
        service.markReady(7L, 1L, 5L, ready(1, false, line("DRY-001", 2, null), line("prd-001", 1, "1.05")), "ip");

        // 2.58 + 1.69 × 1.05 (= 1.77) + 1 bag 0.25 = 4.60 €; no approval needed → okBy null
        verify(repo).markReady(1L, 5L, 1, new BigDecimal("0.25"), new BigDecimal("4.60"), null);
        verify(repo).saveLine(100L, "PICKED", 2, null, null, new BigDecimal("2.58"));
        verify(repo).saveLine(101L, "PICKED", 1, new BigDecimal("1.05"), null, new BigDecimal("1.77"));
        verify(repo).addHistory(5L, "PICKING", "READY", 7L);
        verify(audit).log(eq(7L), eq("ORDER_READY"), eq("ORDER"), eq(5L), eq("ip"), any());
    }

    @Test
    void onlyAnOrderBeingPickedCanBecomeReady() {
        when(repo.head(1L, 5L)).thenReturn(Optional.of(head("PENDING")));
        refused(ready(0, false, line("DRY-001", 2, null), line("PRD-001", 1, "1")), "WRONG_STATUS");
    }

    @Test
    void everyLineMustBeThereExactlyOnce() {
        refused(ready(0, false, line("DRY-001", 2, null)), "LINES_INCOMPLETE");
        refused(ready(0, false, line("DRY-001", 2, null), line("PRD-001", 1, "1"), line("XYZ-1", 1, null)), "UNKNOWN_LINE");
        refused(ready(0, false, line("DRY-001", 3, null), line("PRD-001", 1, "1")), "PICKED_MORE_THAN_ORDERED");
    }

    @Test
    void wrongWeightIsRefused() {
        refused(ready(0, false, line("DRY-001", 2, null), line("PRD-001", 1, null)), "WEIGHT_MISSING");
        refused(ready(0, false, line("DRY-001", 2, null), line("PRD-001", 1, "15")), "WEIGHT_OUT_OF_RANGE");
    }

    @Test
    void missingProductWithoutACallIsRefused() {
        when(repo.callCount(5L)).thenReturn(0);
        refused(ready(1, true, line("DRY-001", 1, null), line("PRD-001", 1, "1")), "CALL_NEEDED");
    }

    @Test
    void missingProductWithACallButWithoutTheTickIsRefused() {
        when(repo.callCount(5L)).thenReturn(1);
        refused(ready(1, false, line("DRY-001", 1, null), line("PRD-001", 1, "1")), "CUSTOMER_APPROVAL_NEEDED");
    }

    @Test
    void missingProductWithCallAndTickIsSavedAsApprovedWithTheEmployee() {
        when(repo.callCount(5L)).thenReturn(1);

        service.markReady(7L, 1L, 5L, ready(0, true, line("DRY-001", 0, null), line("PRD-001", 1, "1")), "ip");

        verify(repo).markReady(1L, 5L, 0, new BigDecimal("0.25"), new BigDecimal("1.69"), 7L);   // okBy = employee
        verify(repo).saveLine(100L, "REMOVED", 0, null, "APPROVED", BigDecimal.ZERO);
    }

    @Test
    void callWithAnswerOnlyWhenReached() {
        when(repo.head(1L, 5L)).thenReturn(Optional.of(head("PICKING")));
        assertThatThrownBy(() -> service.logCall(7L, 1L, 5L, new OrderService.CallRequest("MISSING_ITEM", "NO_ANSWER", "AGREED_REMOVAL", null)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("INVALID_CALL"));

        service.logCall(7L, 1L, 5L, new OrderService.CallRequest("missing_item", "reached", "agreed_removal", "ok"));
        verify(repo).insertCall(5L, "MISSING_ITEM", "REACHED", "AGREED_REMOVAL", 7L, "ok");
    }

    @Test
    void noCallsOnAReadyOrder() {
        when(repo.head(1L, 5L)).thenReturn(Optional.of(head("READY")));
        assertThatThrownBy(() -> service.logCall(7L, 1L, 5L, new OrderService.CallRequest("WEIGHT", "NO_ANSWER", null, null)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("WRONG_STATUS"));
    }
}
