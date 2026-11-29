package com.vetispilot.order;

import com.vetispilot.auth.JwtService.TokenUser;
import com.vetispilot.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET  /api/v1/orders?channel=HTGO&tab=PENDING – one tab of the order list plus the numbers on all tabs (US-07)
 * GET  /api/v1/orders/{id}                     – order details with lines and status history (US-08)
 * POST /api/v1/orders/{id}/start               – start picking: PENDING → PICKING (US-09)
 * POST /api/v1/orders/{id}/calls               – log a call to the customer (US-35)
 * POST /api/v1/orders/{id}/ready               – ready with the amount protection (US-10, US-44, US-45)
 * POST /api/v1/orders/{id}/cancel              – cancel by the branch with the call rules (US-12)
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

    /** US-35: log a call to the customer, e.g. {"purpose":"MISSING_ITEM","result":"REACHED","answer":"AGREED_REMOVAL"} */
    @PostMapping("/{id}/calls")
    @ResponseStatus(HttpStatus.CREATED)
    public OrderViews.Detail call(@AuthenticationPrincipal TokenUser who, @PathVariable long id,
                                  @Valid @RequestBody OrderService.CallRequest body) {
        return orders.logCall(who.userId(), branchOf(who), id, body);
    }

    /** US-12: the branch cancels with a reason, e.g. {"reason":"CUSTOMER_UNREACHABLE"} – the call rules decide. */
    @PostMapping("/{id}/cancel")
    public OrderViews.Detail cancel(@AuthenticationPrincipal TokenUser who, @PathVariable long id,
                                    @Valid @RequestBody OrderService.CancelRequest body, HttpServletRequest request) {
        return orders.cancel(who.userId(), branchOf(who), id, body.reason(), request.getRemoteAddr());
    }

    /** US-10, US-44, US-45: PICKING → READY with the amount protection; the answer is the updated order. */
    @PostMapping("/{id}/ready")
    public OrderViews.Detail ready(@AuthenticationPrincipal TokenUser who, @PathVariable long id,
                                   @Valid @RequestBody OrderService.ReadyRequest body, HttpServletRequest request) {
        return orders.markReady(who.userId(), branchOf(who), id, body, request.getRemoteAddr());
    }

    private static long branchOf(TokenUser who) {
        if (who.branchId() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NO_BRANCH", "This account is not linked to a branch.");
        }
        return who.branchId();
    }
}
