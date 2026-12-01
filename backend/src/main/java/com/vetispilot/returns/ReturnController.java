package com.vetispilot.returns;

import com.vetispilot.auth.JwtService.TokenUser;
import com.vetispilot.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The branch's side of returns (login needed, branch from the token):
 * GET  /api/v1/returns?channel=HTGO&status=REQUESTED – list with lines and handover
 * GET  /api/v1/returns/{id}
 * POST /api/v1/returns/{id}/approve                  – US-19
 * POST /api/v1/returns/{id}/reject   {"reason":…}    – US-19, reason required
 * POST /api/v1/returns/{id}/qr       {"allChecked":true} – one-time QR code, only while the courier is at the store (US-48)
 * POST /api/v1/returns/{id}/refuse   {"reason":…}    – goods broken / different / missing: no QR, no refund
 */
@RestController
@RequestMapping("/api/v1/returns")
public class ReturnController {

    private final ReturnService returns;

    public ReturnController(ReturnService returns) {
        this.returns = returns;
    }

    @GetMapping
    public List<ReturnViews.Detail> list(@AuthenticationPrincipal TokenUser who, @RequestParam(required = false) String channel,
                                         @RequestParam(required = false) String status) {
        return returns.list(branchOf(who), channel, status);
    }

    @GetMapping("/{id}")
    public ReturnViews.Detail detail(@AuthenticationPrincipal TokenUser who, @PathVariable long id) {
        return returns.detail(branchOf(who), id);
    }

    @PostMapping("/{id}/approve")
    public ReturnViews.Detail approve(@AuthenticationPrincipal TokenUser who, @PathVariable long id, HttpServletRequest req) {
        return returns.approve(who.userId(), branchOf(who), id, req.getRemoteAddr());
    }

    @PostMapping("/{id}/reject")
    public ReturnViews.Detail reject(@AuthenticationPrincipal TokenUser who, @PathVariable long id,
                                     @Valid @RequestBody ReturnService.Reason body, HttpServletRequest req) {
        return returns.reject(who.userId(), branchOf(who), id, body.reason(), req.getRemoteAddr());
    }

    @PostMapping("/{id}/qr")
    public ReturnViews.Qr qr(@AuthenticationPrincipal TokenUser who, @PathVariable long id,
                             @RequestBody ReturnService.QrRequest body, HttpServletRequest req) {
        return returns.createQr(who.userId(), branchOf(who), id, body.allChecked(), req.getRemoteAddr());
    }

    @PostMapping("/{id}/refuse")
    public ReturnViews.Detail refuse(@AuthenticationPrincipal TokenUser who, @PathVariable long id,
                                     @Valid @RequestBody ReturnService.Reason body, HttpServletRequest req) {
        return returns.refuseHandover(who.userId(), branchOf(who), id, body.reason(), req.getRemoteAddr());
    }

    private static long branchOf(TokenUser who) {
        if (who.branchId() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NO_BRANCH", "This account is not linked to a branch.");
        }
        return who.branchId();
    }
}
