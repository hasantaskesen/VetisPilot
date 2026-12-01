package com.vetispilot.discount;

import com.vetispilot.auth.JwtService.TokenUser;
import com.vetispilot.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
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
 * GET  /api/v1/discounts?channel=HTGO  – running discounts first, then the last ended ones
 * POST /api/v1/discounts               – start a discount (201)
 * POST /api/v1/discounts/{id}/stop     – stop a running discount
 */
@RestController
@RequestMapping("/api/v1/discounts")
public class DiscountController {

    private final DiscountService discounts;

    public DiscountController(DiscountService discounts) {
        this.discounts = discounts;
    }

    @GetMapping
    public List<DiscountRepository.View> list(@AuthenticationPrincipal TokenUser who, @RequestParam String channel) {
        return discounts.list(branchOf(who), channel);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DiscountService.Created create(@AuthenticationPrincipal TokenUser who, @RequestBody DiscountService.CreateRequest in,
                                          HttpServletRequest req) {
        return discounts.create(who.userId(), branchOf(who), in, req.getRemoteAddr());
    }

    @PostMapping("/{id}/stop")
    public DiscountRepository.View stop(@AuthenticationPrincipal TokenUser who, @PathVariable long id, HttpServletRequest req) {
        return discounts.stop(who.userId(), branchOf(who), id, req.getRemoteAddr());
    }

    private static long branchOf(TokenUser who) {
        if (who.branchId() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NO_BRANCH", "This account is not linked to a branch.");
        }
        return who.branchId();
    }
}
