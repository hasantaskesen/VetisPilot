package com.vetispilot.product;

import com.vetispilot.auth.JwtService.TokenUser;
import com.vetispilot.common.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET   /api/v1/products?q=milk&category=DRY      – products of the logged-in employee's branch
 * PATCH /api/v1/products/{sku}/sale  {"channel":"GK","onSale":false} – open / close the sale in one channel
 *
 * The branch always comes from the login token, never from the request – nobody can look into another branch.
 */
@RestController
@RequestMapping("/api/v1/products")
public class ProductController {

    private final ProductService products;

    public ProductController(ProductService products) {
        this.products = products;
    }

    public record SaleChange(@NotBlank String channel, @NotNull Boolean onSale) { }

    @GetMapping
    public List<ProductView> list(@AuthenticationPrincipal TokenUser who,
                                  @RequestParam(required = false) String q,
                                  @RequestParam(required = false) String category) {
        return products.list(branchOf(who), q, category);
    }

    @PatchMapping("/{sku}/sale")
    public ProductView changeSale(@AuthenticationPrincipal TokenUser who, @PathVariable String sku,
                                  @Valid @RequestBody SaleChange body, HttpServletRequest request) {
        return products.setSale(who.userId(), branchOf(who), sku, body.channel(), body.onSale(), request.getRemoteAddr());
    }

    /** Sellers and admins have no branch of their own yet; choosing a branch comes with US-21. */
    private static long branchOf(TokenUser who) {
        if (who.branchId() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NO_BRANCH", "This account is not linked to a branch.");
        }
        return who.branchId();
    }
}
