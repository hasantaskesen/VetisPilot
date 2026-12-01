package com.vetispilot.channel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vetispilot.audit.AuditLogger;
import com.vetispilot.common.ApiException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** US-11 and the channel part of US-12: on the way, delivered, cancelled by the customer (E6 – E8). */
class ChannelStatusServiceTest {

    private final ChannelOrderRepository repo = mock(ChannelOrderRepository.class);
    private final AuditLogger audit = mock(AuditLogger.class);
    private final ChannelStatusService service = new ChannelStatusService(repo, audit);

    private static ChannelStatusService.StatusMessage msg(String no, Integer part, String status, String reason) {
        return new ChannelStatusService.StatusMessage(no, part, status, reason, "Ali D.");
    }

    private void rows(ChannelOrderRepository.Row... rows) {
        when(repo.rows((short) 1, "HT-1")).thenReturn(List.of(rows));
    }

    private void refused(ChannelStatusService.StatusMessage m, String code) {
        assertThatThrownBy(() -> service.apply("HTGO", m, "ip"))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo(code));
    }

    @BeforeEach
    void setUp() {
        when(repo.channelId("HTGO")).thenReturn(Optional.of((short) 1));
        when(repo.moveStatus(anyLong(), anyString(), anyString())).thenReturn(1);
    }

    @Test
    void courierPicksUpAReadyOrderThenDeliversIt() {
        rows(new ChannelOrderRepository.Row(5L, null, "READY"));
        var r = service.apply("HTGO", msg("HT-1", null, "on_the_way", null), "ip");
        assertThat(r.changed()).isTrue();
        verify(repo).moveStatus(5L, "READY", "ON_THE_WAY");
        verify(repo).addChannelHistory(5L, "READY", "ON_THE_WAY", "Courier Ali D.");

        rows(new ChannelOrderRepository.Row(5L, null, "ON_THE_WAY"));
        service.apply("HTGO", msg("HT-1", null, "DELIVERED", null), "ip");
        verify(repo).moveStatus(5L, "ON_THE_WAY", "DELIVERED");
    }

    @Test
    void deliveredForAPendingOrderIsRefusedAndLogged() {
        rows(new ChannelOrderRepository.Row(5L, null, "PENDING"));
        refused(msg("HT-1", null, "DELIVERED", null), "STATUS_NOT_ALLOWED");
        verify(repo, never()).moveStatus(anyLong(), anyString(), anyString());
        verify(audit).log(isNull(), eq("CHANNEL_STATUS_REFUSED"), eq("CHANNEL"), isNull(), eq("ip"), any());
    }

    @Test
    void sameMessageTwiceChangesNothing() {
        rows(new ChannelOrderRepository.Row(5L, null, "DELIVERED"));
        var r = service.apply("HTGO", msg("HT-1", null, "DELIVERED", null), "ip");
        assertThat(r.changed()).isFalse();
        verify(repo, never()).moveStatus(anyLong(), anyString(), anyString());
    }

    @Test
    void splitOrderNeedsThePartBecauseEveryPartHasItsOwnCourier() {
        rows(new ChannelOrderRepository.Row(5L, 1, "READY"), new ChannelOrderRepository.Row(6L, 2, "READY"));
        refused(msg("HT-1", null, "ON_THE_WAY", null), "PART_REQUIRED");

        service.apply("HTGO", msg("HT-1", 2, "ON_THE_WAY", null), "ip");
        verify(repo).moveStatus(6L, "READY", "ON_THE_WAY");
        verify(repo, never()).moveStatus(eq(5L), anyString(), anyString());
    }

    @Test
    void customerCancelBeforeReadyCancelsEveryPart() {
        rows(new ChannelOrderRepository.Row(5L, 1, "PENDING"), new ChannelOrderRepository.Row(6L, 2, "PICKING"));
        var r = service.apply("HTGO", msg("HT-1", null, "CANCELLED", "customer_cancelled"), "ip");
        assertThat(r.partsChanged()).isEqualTo(2);
        verify(repo).cancelByChannel(5L, "CUSTOMER_CANCELLED");
        verify(repo).cancelByChannel(6L, "CUSTOMER_CANCELLED");
    }

    @Test
    void customerCancelAfterReadyIsRefusedItBecomesAReturn() {
        rows(new ChannelOrderRepository.Row(5L, 1, "PICKING"), new ChannelOrderRepository.Row(6L, 2, "READY"));
        refused(msg("HT-1", null, "CANCELLED", "CUSTOMER_CANCELLED"), "STATUS_NOT_ALLOWED");
        verify(repo, never()).cancelByChannel(anyLong(), anyString());
    }

    @Test
    void channelCancelNeedsAChannelReason() {
        rows(new ChannelOrderRepository.Row(5L, null, "PENDING"));
        refused(msg("HT-1", null, "CANCELLED", "BRANCH_OVERLOADED"), "REASON_NOT_ALLOWED");
    }

    @Test
    void unknownOrderGives404() {
        when(repo.rows((short) 1, "HT-9")).thenReturn(List.of());
        refused(msg("HT-9", null, "DELIVERED", null), "UNKNOWN_ORDER");
    }
}
