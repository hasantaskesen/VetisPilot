package com.vetispilot.returns;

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
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Returns from request to refund (US-18, US-19, US-47 – US-49), without a database. */
class ReturnServiceTest {

    private final ReturnRepository repo = mock(ReturnRepository.class);
    private final AuditLogger audit = mock(AuditLogger.class);
    private final ReturnService service = new ReturnService(repo, audit);

    private static ReturnRepository.Head head(String status) {
        return new ReturnRepository.Head(9L, "R-1", 5L, "HT-1", "HTGO", status, "DAMAGED", "broken", new BigDecimal("0.49"),
                Instant.now(), null, null, null, null);
    }

    private static ReturnRepository.Handover handover(String status) {
        return new ReturnRepository.Handover(1L, status, "Ali D.", null, null, null, null);
    }

    private void code(Runnable r, String expected) {
        assertThatThrownBy(r::run).isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getCode()).isEqualTo(expected));
    }

    @BeforeEach
    void setUp() {
        when(repo.head(2L, 9L)).thenReturn(Optional.of(head("REQUESTED")));
        when(repo.headAnyBranch(9L)).thenReturn(Optional.of(head("APPROVED")));
    }

    // ---------- decisions ----------

    @Test
    void approvingCreatesTheHandoverSoTheChannelSendsACourier() {
        when(repo.approve(9L, 7L)).thenReturn(1);
        service.approve(7L, 2L, 9L, "ip");
        verify(repo).createHandover(9L);
        verify(audit).log(7L, "RETURN_APPROVED", "RETURN", 9L, "ip");
    }

    @Test
    void onlyARequestedReturnCanBeDecided() {
        when(repo.approve(9L, 7L)).thenReturn(0);
        code(() -> service.approve(7L, 2L, 9L, "ip"), "WRONG_STATUS");
        verify(repo, never()).createHandover(anyLong());
    }

    // ---------- QR code at the store ----------

    @Test
    void qrCodeOnlyWhileTheCourierIsAtTheStore() {
        when(repo.handover(9L)).thenReturn(Optional.of(handover("ON_WAY")));
        code(() -> service.createQr(7L, 2L, 9L, true, "ip"), "COURIER_NOT_AT_STORE");
    }

    @Test
    void qrCodeOnlyWhenEveryProductIsTicked() {
        when(repo.handover(9L)).thenReturn(Optional.of(handover("AT_STORE")));
        code(() -> service.createQr(7L, 2L, 9L, false, "ip"), "ITEMS_NOT_CHECKED");
    }

    @Test
    void qrCodeIsRandomAndOnlyItsHashIsStored() {
        when(repo.handover(9L)).thenReturn(Optional.of(handover("AT_STORE")));
        when(repo.createQr(eq(9L), anyString(), eq(7L))).thenReturn(1);

        var qr = service.createQr(7L, 2L, 9L, true, "ip");

        assertThat(qr.token()).hasSize(24);
        assertThat(qr.courierUrl()).endsWith(qr.token());
        verify(repo).createQr(9L, ReturnService.sha256(qr.token()), 7L);     // the plain code is never saved
    }

    @Test
    void refusingTheGoodsOnlyAtTheStore() {
        when(repo.refuseHandover(9L, 7L, "bottle broken")).thenReturn(0);
        code(() -> service.refuseHandover(7L, 2L, 9L, "bottle broken", "ip"), "COURIER_NOT_AT_STORE");
    }

    // ---------- courier scans ----------

    @Test
    void scanningAValidCodeReceivesAndRefunds() {
        when(repo.receiveByToken(ReturnService.sha256("abc"))).thenReturn(Optional.of(9L));
        when(repo.handover(9L)).thenReturn(Optional.of(handover("RECEIVED")));

        var view = service.confirmByCourier("abc", "ip");

        assertThat(view.status()).isEqualTo("RECEIVED");
        verify(repo).markRefunded(9L);
        verify(audit).log(null, "RETURN_REFUNDED", "RETURN", 9L, "ip");
    }

    @Test
    void aUsedOrWrongCodeIsRefused() {
        when(repo.receiveByToken(anyString())).thenReturn(Optional.empty());
        code(() -> service.confirmByCourier("used", "ip"), "INVALID_CODE");
        verify(repo, never()).markRefunded(anyLong());
    }

    // ---------- request from the channel ----------

    private static ReturnService.ChannelRequest request(String sku, int qty) {
        return new ReturnService.ChannelRequest("R-9", "HT-1", null, List.of(new ReturnService.RequestItem(sku, qty)),
                "damaged", "Bottle burst");
    }

    @Test
    void onlyADeliveredOrderCanBeReturned() {
        when(repo.findByChannelNo((short) 1, "R-9")).thenReturn(Optional.empty());
        when(repo.deliveredPart((short) 1, "HT-1", 1)).thenReturn(Optional.of(new ReturnRepository.OrderRow(5L, 2L, "ON_THE_WAY")));
        code(() -> service.request((short) 1, "HTGO", request("BEV-001", 1), "ip"), "ORDER_NOT_DELIVERED");
    }

    @Test
    void notMoreThanDeliveredAndNotYetReturned() {
        when(repo.findByChannelNo((short) 1, "R-9")).thenReturn(Optional.empty());
        when(repo.deliveredPart((short) 1, "HT-1", 1)).thenReturn(Optional.of(new ReturnRepository.OrderRow(5L, 2L, "DELIVERED")));
        when(repo.returnableLines(5L)).thenReturn(List.of(
                new ReturnRepository.ReturnableLine(50L, "BEV-001", 6, 5, new BigDecimal("0.49"))));   // 5 of 6 already returned
        code(() -> service.request((short) 1, "HTGO", request("BEV-001", 2), "ip"), "TOO_MANY");

        when(repo.insertReturn(anyLong(), anyString(), anyString(), anyString(), any())).thenReturn(77L);
        var r = service.request((short) 1, "HTGO", request("BEV-001", 1), "ip");
        assertThat(r.refundAmount()).isEqualByComparingTo("0.49");
        verify(repo).insertReturn(5L, "R-9", "DAMAGED", "Bottle burst", new BigDecimal("0.49"));
        verify(repo).insertLine(77L, 50L, 1);
    }

    @Test
    void courierStepsOnlyInOrder() {
        when(repo.findByChannelNo((short) 1, "R-1")).thenReturn(Optional.of(9L));
        when(repo.handover(9L)).thenReturn(Optional.of(handover("ASSIGNING")));
        code(() -> service.courierUpdate((short) 1, new ReturnService.CourierUpdate("R-1", "AT_STORE", null), "ip"), "WRONG_STATUS");

        when(repo.courierStep(9L, "ASSIGNING", "ON_WAY", "Ali D.")).thenReturn(1);
        var r = service.courierUpdate((short) 1, new ReturnService.CourierUpdate("R-1", "on_way", "Ali D."), "ip");
        assertThat(r.changed()).isTrue();
    }
}
