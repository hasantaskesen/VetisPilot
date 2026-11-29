package com.vetispilot.channel;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.vetispilot.auth.JwtService;
import com.vetispilot.auth.SecurityConfig;
import com.vetispilot.common.ApiErrorHandler;
import com.vetispilot.common.ApiException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Web layer of the channel intake: no login token, signature first, 201 / 200 / 400 / 401. */
@WebMvcTest(ChannelOrderController.class)
@Import({SecurityConfig.class, JwtService.class, ApiErrorHandler.class})
@TestPropertySource(properties = "vetispilot.security.jwt-secret=test-secret-that-is-long-enough-for-hmac-256")
class ChannelOrderControllerTest {

    private static final String BODY = "{\"orderNo\":\"HT-1\",\"branchId\":2,\"items\":[{\"sku\":\"DRY-001\",\"quantity\":2}]}";

    @Autowired private MockMvc mvc;
    @MockitoBean private ChannelOrderService service;

    private org.springframework.test.web.servlet.ResultActions send(String body) throws Exception {
        return mvc.perform(post("/api/v1/channels/HTGO/orders").contentType(MediaType.APPLICATION_JSON)
                .header("X-VP-Timestamp", "1").header("X-VP-Signature", "abc").content(body));
    }

    @Test
    void newOrderGives201WithoutALoginToken() throws Exception {
        when(service.verify(eq("HTGO"), eq("1"), eq("abc"), eq(BODY), anyString())).thenReturn("HTGO");
        when(service.receive(eq("HTGO"), any(), anyString()))
                .thenReturn(new ChannelOrderService.Receipt(50L, "HT-1", "PENDING", false, 1, List.of()));

        send(BODY).andExpect(status().isCreated()).andExpect(jsonPath("$.orderId").value(50));
    }

    @Test
    void knownOrderGives200AndDuplicateTrue() throws Exception {
        when(service.verify(any(), any(), any(), any(), any())).thenReturn("HTGO");
        when(service.receive(eq("HTGO"), any(), anyString()))
                .thenReturn(new ChannelOrderService.Receipt(50L, "HT-1", "PENDING", true, 1, List.of()));

        send(BODY).andExpect(status().isOk()).andExpect(jsonPath("$.duplicate").value(true));
    }

    @Test
    void wrongSignatureGives401() throws Exception {
        when(service.verify(any(), any(), any(), any(), any()))
                .thenThrow(new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNATURE", "wrong"));

        send(BODY).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").value("INVALID_SIGNATURE"));
    }

    @Test
    void brokenJsonOrMissingFieldsGive400() throws Exception {
        when(service.verify(any(), any(), any(), any(), any())).thenReturn("HTGO");

        send("{not json").andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_JSON"));
        send("{\"orderNo\":\"HT-1\",\"branchId\":2,\"items\":[]}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_INPUT"));
    }
}
