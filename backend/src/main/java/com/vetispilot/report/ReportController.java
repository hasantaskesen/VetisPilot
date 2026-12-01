package com.vetispilot.report;

import com.vetispilot.auth.JwtService.TokenUser;
import com.vetispilot.common.ApiException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * GET /api/v1/reports?channel=HTGO&period=WEEK – sales report of one channel (US-52)
 * GET /api/v1/reports/home                    – home page: open orders, pending returns and today per channel
 */
@RestController
@RequestMapping("/api/v1/reports")
public class ReportController {

    private final ReportService reports;

    public ReportController(ReportService reports) {
        this.reports = reports;
    }

    @GetMapping
    public ReportService.Report report(@AuthenticationPrincipal TokenUser who, @RequestParam String channel,
                                       @RequestParam(required = false) String period) {
        return reports.report(branchOf(who), channel, period);
    }

    @GetMapping("/home")
    public List<ReportService.ChannelToday> home(@AuthenticationPrincipal TokenUser who) {
        return reports.home(branchOf(who));
    }

    private static long branchOf(TokenUser who) {
        if (who.branchId() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "NO_BRANCH", "This account is not linked to a branch.");
        }
        return who.branchId();
    }
}
