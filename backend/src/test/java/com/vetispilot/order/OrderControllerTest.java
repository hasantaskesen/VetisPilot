package com.vetispilot.order;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vetispilot.auth.AppUser;
import com.vetispilot.auth.JwtService;
import com.vetispilot.auth.SecurityConfig;
import com.vetispilot.common.ApiErrorHandler;
import com.vetispilot.common.ApiException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Web layer of the order API: login needed, branch from the token, JSON shape, error codes. */
@WebMvcTest(OrderController.class)
@Import({SecurityConfig.class, JwtService.class, ApiErrorHandler.class})
@TestPropertySource(properties = {"vetispilot.security.jwt-secret=test-secret-that-is-long-enough-for-hmac-256",
        "vetispilot.security.token-hours=8"})
class OrderControllerTest {

    private static final AppUser NADIA = new AppUser(2L, "nadia@x.example", "h", "Nadia", AppUser.Role.BRANCH_EMPLOYEE,
            1L, 5L, "tr", true);

    @Autowired private MockMvc mvc;
    @Autowired private JwtService jwt;
    @MockitoBean private OrderService orders;

    private String token() {
        return "Bearer " + jwt.create(NADIA, Instant.now()).value();
    }

    @Test
    void listNeedsALogin() throws Exception {
        mvc.perform(get("/api/v1/orders")).andExpect(status().isUnauthorized());
    }

    @Test
    void listReturnsTabCountsAndRows() throws Exception {
        var row = new OrderViews.Summary(11L, "HT-10481", null, "HTGO", "PENDING", Instant.now(), 13, 5, new BigDecimal("9.55"));
        when(orders.list(5L, "HTGO", "PENDING")).thenReturn(new OrderViews.ListResult("PENDING",
                Map.of("PENDING", 3, "ALL", 7), List.of(row)));

        mvc.perform(get("/api/v1/orders").param("channel", "HTGO").param("tab", "PENDING").header("Authorization", token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.PENDING").value(3))
                .andExpect(jsonPath("$.orders[0].orderNo").value("HT-10481"))
                .andExpect(jsonPath("$.orders[0].waitingMinutes").value(13));
    }

    @Test
    void startOnAnOrderThatIsNotPendingGives409() throws Exception {
        when(orders.startPicking(eq(2L), eq(5L), eq(11L), any()))
                .thenThrow(new ApiException(HttpStatus.CONFLICT, "WRONG_STATUS", "already picking"));

        mvc.perform(post("/api/v1/orders/11/start").header("Authorization", token()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("WRONG_STATUS"));
    }

    @Test
    void unknownOrderGives404() throws Exception {
        when(orders.detail(5L, 999L)).thenThrow(new ApiException(HttpStatus.NOT_FOUND, "ORDER_NOT_FOUND", "not found"));

        mvc.perform(get("/api/v1/orders/999").header("Authorization", token()))
                .andExpect(status().isNotFound());
    }
}
