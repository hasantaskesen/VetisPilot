package com.vetispilot.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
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
import org.junit.jupiter.api.Test;

/** Order list, details and "start picking" without a database (US-07, US-08, US-09). */
class OrderServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-29T10:00:00Z");

    private final OrderRepository repo = mock(OrderRepository.class);
    private final AuditLogger audit = mock(AuditLogger.class);
    private final OrderService service = new OrderService(repo, audit, Clock.fixed(NOW, ZoneOffset.UTC));

    private static OrderRepository.Row row(long id, String status, int minutesAgo) {
        return new OrderRepository.Row(id, "HT-" + id, null, "HTGO", status, NOW.minusSeconds(minutesAgo * 60L), 3,
                new BigDecimal("9.55"));
    }

    private static OrderRepository.Head head(long id, String status) {
        return new OrderRepository.Head(id, "HT-" + id, null, "HTGO", status, NOW, null, new BigDecimal("9.55"), null, null, null);
    }

    @Test
    void pendingTabOpensFirstAndCountsEveryTab() {
        when(repo.countByStatus(1L, "HTGO")).thenReturn(Map.of("PENDING", 3, "PICKING", 1, "DELIVERED", 2));
        when(repo.list(1L, "HTGO", "PENDING")).thenReturn(List.of(row(1, "PENDING", 13)));

        var result = service.list(1L, "htgo", null);

        assertThat(result.tab()).isEqualTo("PENDING");
        assertThat(result.counts()).containsExactly(Map.entry("PENDING", 3), Map.entry("PICKING", 1), Map.entry("READY", 0),
                Map.entry("ALL", 6), Map.entry("CANCELLED", 0));
        assertThat(result.orders().get(0).waitingMinutes()).isEqualTo(13);
    }

    @Test
    void allTabHasNoStatusFilterAndOnlyPendingOrdersHaveWaitingTime() {
        when(repo.countByStatus(1L, null)).thenReturn(Map.of());
        when(repo.list(1L, null, null)).thenReturn(List.of(row(1, "PENDING", 5), row(2, "DELIVERED", 90)));

        var orders = service.list(1L, null, "all").orders();

        assertThat(orders.get(0).waitingMinutes()).isEqualTo(5);
        assertThat(orders.get(1).waitingMinutes()).isNull();
    }

    @Test
    void unknownTabGives400() {
        assertThatThrownBy(() -> service.list(1L, null, "SOMETHING"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("UNKNOWN_TAB"));
    }

    @Test
    void orderOfAnotherBranchIsNotFound() {
        when(repo.head(1L, 99L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.detail(1L, 99L))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("ORDER_NOT_FOUND"));
    }

    @Test
    void startPickingWritesHistoryAndAudit() {
        when(repo.startPicking(1L, 5L)).thenReturn(1);
        when(repo.head(1L, 5L)).thenReturn(Optional.of(head(5, "PICKING")));

        var detail = service.startPicking(7L, 1L, 5L, "ip");

        assertThat(detail.status()).isEqualTo("PICKING");
        verify(repo).addHistory(5L, "PENDING", "PICKING", 7L);
        verify(audit).log(7L, "ORDER_PICKING_STARTED", "ORDER", 5L, "ip");
    }

    @Test
    void secondClickOnAnOrderAlreadyBeingPickedGives409() {
        when(repo.startPicking(1L, 5L)).thenReturn(0);                       // somebody else was faster
        when(repo.head(1L, 5L)).thenReturn(Optional.of(head(5, "PICKING")));

        assertThatThrownBy(() -> service.startPicking(7L, 1L, 5L, "ip"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo("WRONG_STATUS"));
        verify(repo, never()).addHistory(anyLong(), anyString(), anyString(), anyLong());
    }
}
