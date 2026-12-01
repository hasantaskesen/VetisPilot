package com.vetispilot.review;

import com.vetispilot.auth.JwtService.TokenUser;
import com.vetispilot.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** GET /api/v1/reviews?channel=HTGO – average, star distribution, the three criteria and the latest 20 reviews (US-51). */
@RestController
@RequestMapping("/api/v1/reviews")
public class ReviewController {

    private final ReviewService reviews;

    public ReviewController(ReviewService reviews) {
        this.reviews = reviews;
    }

    @GetMapping
    public ReviewService.Summary summary(@AuthenticationPrincipal TokenUser who, @RequestParam String channel) {
        if (who.branchId() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NO_BRANCH", "This account is not linked to a branch.");
        }
        return reviews.summary(who.branchId(), channel);
    }
}
