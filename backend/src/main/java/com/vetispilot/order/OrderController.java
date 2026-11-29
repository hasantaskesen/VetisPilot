package com.vetispilot.order;

import com.vetispilot.auth.JwtService.TokenUser;
import com.vetispilot.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET  /api/v1/orders?channel=HTGO&tab=PENDING – one tab of the order list plus the numbers on all tabs (US-07)
 * GET  /api/v1/orders/{id}                     – order details with lines and status history (US-08)
 * POST /api/v1/orders/{id}/start               – start picking: PENDING → PICKING (US-09)
 *
 * As everywhere, the branch comes from the login token.
 */
@RestController
@RequestMapping("/api/v1/orders")
public class OrderController {

    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    @GetMapping
    public OrderViews.ListResult list(@AuthenticationPrincipal TokenUser who,
                                      @RequestParam(required = false) String channel,
                                      @RequestParam(required = false) String tab) {
        return orders.list(branchOf(who), channel, tab);
    }

    @GetMapping("/{id}")
    public OrderViews.Detail detail(@AuthenticationPrincipal TokenUser who, @PathVariable long id) {
        return orders.detail(branchOf(who), id);
    }

    @PostMapping("/{id}/start")
    public OrderViews.Detail start(@AuthenticationPrincipal TokenUser who, @PathVariable long id, HttpServletRequest request) {
        return orders.startPicking(who.userId(), branchOf(who), id, request.getRemoteAddr());
    }

    private static long branchOf(TokenUser who) {
        if (who.branchId() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NO_BRANCH", "This account is not linked to a branch.");
        }
        return who.branchId();
    }
}
