package com.vetispilot.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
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

/** Cancellation by the branch (US-12, PD-09): reason first, then the call rules, never after READY. */
class OrderCancelTest {

    private static final Instant NOW = Instant.parse("2026-11-29T10:00:00Z");

    private final OrderRepository repo = mock(OrderRepository.class);
    private final AuditLogger audit = mock(AuditLogger.class);
    private final OrderService service = new OrderService(repo, audit, Clock.fixed(NOW, ZoneOffset.UTC));

    private static OrderRepository.Head head(String status) {
        return new OrderRepository.Head(5L, "HT-1", null, "HTGO", status, NOW, null, new BigDecimal("9.55"), null, null, null);
    }

    /** all calls, seconds between first and last, unanswered calls, seconds between those, customer agreed */
    private void calls(int all, long span, int noAnswer, long spanNoAnswer, boolean agreed) {
        when(repo.callStats(5L)).thenReturn(new OrderRepository.CallStats(all, span, noAnswer, spanNoAnswer, agreed));
    }

    @BeforeEach
    void setUp() {
        when(repo.head(1L, 5L)).thenReturn(Optional.of(head("PICKING")));
        when(repo.cancelByBranch(anyLong(), anyLong(), anyString())).thenReturn(1);
        when(repo.affectsStoreScore(5L)).thenReturn(Optional.of(true));
        calls(0, 0, 0, 0, false);
        when(repo.parts(5L)).thenReturn(List.of(new OrderRepository.Part(5L, null, "PICKING")));
    }

    private void refused(String reason, String code) {
        assertThatThrownBy(() -> service.cancel(7L, 1L, 5L, reason, "ip"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo(code));
        verify(repo, never()).cancelByBranch(anyLong(), anyLong(), anyString());
    }

    @Test
    void branchOverloadedNeedsNoCall() {
        service.cancel(7L, 1L, 5L, "branch_overloaded", "ip");
        verify(repo).cancelByBranch(1L, 5L, "BRANCH_OVERLOADED");
        verify(repo).addHistory(5L, "PICKING", "CANCELLED", 7L, "BRANCH_OVERLOADED");
        verify(audit).log(eq(7L), eq("ORDER_CANCELLED"), eq("ORDER"), eq(5L), eq("ip"), any());
    }

    @Test
    void channelOnlyReasonsAreNotOfferedToTheBranch() {
        refused("WRONG_ADDRESS", "REASON_NOT_ALLOWED");
        refused("CUSTOMER_CANCELLED", "REASON_NOT_ALLOWED");
    }

    @Test
    void readyOrderCannotBeCancelled() {
        when(repo.head(1L, 5L)).thenReturn(Optional.of(head("READY")));
        refused("BRANCH_OVERLOADED", "WRONG_STATUS");
    }

    @Test
    void customerUnreachableNeedsTwoUnansweredCallsTwoMinutesApart() {
        calls(1, 0, 1, 0, false);
        refused("CUSTOMER_UNREACHABLE", "CALLS_NEEDED");
        calls(2, 60, 2, 60, false);                        // two calls, but only 1 minute apart
        refused("CUSTOMER_UNREACHABLE", "CALLS_NEEDED");
        calls(2, 180, 1, 0, false);                        // the customer answered one of them
        refused("CUSTOMER_UNREACHABLE", "CALLS_NEEDED");

        calls(2, 150, 2, 150, false);
        service.cancel(7L, 1L, 5L, "CUSTOMER_UNREACHABLE", "ip");
        verify(repo).cancelByBranch(1L, 5L, "CUSTOMER_UNREACHABLE");
    }

    @Test
    void itemMissingNeedsTwoCallsOrTheCustomersConsent() {
        calls(1, 0, 0, 0, false);
        refused("ITEM_MISSING", "CALLS_NEEDED");

        calls(1, 0, 0, 0, true);                           // one call: customer agreed to cancel
        service.cancel(7L, 1L, 5L, "ITEM_MISSING", "ip");
        verify(repo).cancelByBranch(1L, 5L, "ITEM_MISSING");
    }

    @Test
    void cancellingOnePartOfASplitOrderCancelsEveryOpenPart() {
        when(repo.head(1L, 5L)).thenReturn(Optional.of(new OrderRepository.Head(5L, "HT-1", 1, "HTGO", "PENDING", NOW,
                null, new BigDecimal("9.55"), null, null, null)));
        when(repo.parts(5L)).thenReturn(List.of(new OrderRepository.Part(5L, 1, "PENDING"),
                new OrderRepository.Part(6L, 2, "PICKING")));

        service.cancel(7L, 1L, 5L, "BRANCH_OVERLOADED", "ip");

        verify(repo).cancelByBranch(1L, 5L, "BRANCH_OVERLOADED");
        verify(repo).cancelByBranch(1L, 6L, "BRANCH_OVERLOADED");
        verify(repo).addHistory(6L, "PICKING", "CANCELLED", 7L, "BRANCH_OVERLOADED · with part 1");
    }

    @Test
    void splitOrderWithAPartAlreadyReadyCannotBeCancelled() {
        when(repo.parts(5L)).thenReturn(List.of(new OrderRepository.Part(5L, 1, "PICKING"),
                new OrderRepository.Part(6L, 2, "READY")));
        refused("BRANCH_OVERLOADED", "PART_NOT_OPEN");
    }
}
