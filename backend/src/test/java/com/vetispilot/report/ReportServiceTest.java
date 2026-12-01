package com.vetispilot.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import com.vetispilot.common.ApiException;
import java.math.BigDecimal;
import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

class ReportServiceTest {

    @Test
    void averageBasketLeavesCancelledOrdersOut() {
        var t = ReportService.totals(5, new BigDecimal("120.00"), 1, 2, new BigDecimal("4.50"));
        assertThat(t.avgBasket()).isEqualByComparingTo("30.00");      // 120 / (5 - 1)
        assertThat(t.netRevenue()).isEqualByComparingTo("115.50");
    }

    @Test
    void noLiveOrdersMeansZeroAverageNotDivisionByZero() {
        var t = ReportService.totals(2, BigDecimal.ZERO, 2, 0, BigDecimal.ZERO);
        assertThat(t.avgBasket()).isEqualByComparingTo("0");
    }

    @Test
    void unknownPeriodIsRefused() {
        var service = new ReportService(mock(NamedParameterJdbcTemplate.class), Clock.systemUTC());
        assertThatThrownBy(() -> service.report(1, "HTGO", "decade"))
                .isInstanceOf(ApiException.class).hasMessageContaining("Periods");
    }
}
