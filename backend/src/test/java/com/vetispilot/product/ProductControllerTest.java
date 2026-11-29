package com.vetispilot.product;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Web layer of the product API: login needed, branch from the token, JSON shape, error codes. */
@WebMvcTest(ProductController.class)
@Import({SecurityConfig.class, JwtService.class, ApiErrorHandler.class})
@TestPropertySource(properties = {"vetispilot.security.jwt-secret=test-secret-that-is-long-enough-for-hmac-256",
        "vetispilot.security.token-hours=8"})
class ProductControllerTest {

    private static final AppUser NADIA = new AppUser(2L, "nadia@x.example", "h", "Nadia", AppUser.Role.BRANCH_EMPLOYEE,
            1L, 5L, "tr", true);
    private static final AppUser SELLER = new AppUser(3L, "s@x.example", "h", "Seller", AppUser.Role.SELLER,
            1L, null, "de", true);
    private static final ProductView MILK = new ProductView("DRY-001", "2000000000299", "Milvara", "DRY",
            Map.of("en", "Whole Milk 3.5%", "de", "Vollmilch 3,5 %", "tr", "Tam Yağlı Süt %3,5"),
            Map.of("en", "1 L", "de", "1 L", "tr", "1 L"), new BigDecimal("1.29"), "PIECE", null,
            new BigDecimal("1.05"), 39, null, null, Map.of("HTGO", true, "GK", true));

    @Autowired private MockMvc mvc;
    @Autowired private JwtService jwt;
    @MockitoBean private ProductService products;

    private String tokenOf(AppUser u) {
        return "Bearer " + jwt.create(u, Instant.now()).value();
    }

    @Test
    void listNeedsALogin() throws Exception {
        mvc.perform(get("/api/v1/products")).andExpect(status().isUnauthorized());
    }

    @Test
    void listUsesTheBranchFromTheToken() throws Exception {
        when(products.list(5L, "milk", null)).thenReturn(List.of(MILK));

        mvc.perform(get("/api/v1/products").param("q", "milk").header("Authorization", tokenOf(NADIA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sku").value("DRY-001"))
                .andExpect(jsonPath("$[0].name.de").value("Vollmilch 3,5 %"))
                .andExpect(jsonPath("$[0].onSale.GK").value(true));
    }

    @Test
    void accountWithoutBranchGets403() throws Exception {
        mvc.perform(get("/api/v1/products").header("Authorization", tokenOf(SELLER)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("NO_BRANCH"));
    }

    @Test
    void closingTheSaleReturnsTheUpdatedProduct() throws Exception {
        when(products.setSale(eq(2L), eq(5L), eq("DRY-001"), eq("GK"), eq(false), any())).thenReturn(MILK);

        mvc.perform(patch("/api/v1/products/DRY-001/sale").header("Authorization", tokenOf(NADIA))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"channel\":\"GK\",\"onSale\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value("DRY-001"));
    }

    @Test
    void openingAProductWithoutStockGives409() throws Exception {
        when(products.setSale(anyLong(), anyLong(), any(), any(), anyBoolean(), any()))
                .thenThrow(new ApiException(HttpStatus.CONFLICT, "OUT_OF_STOCK", "out of stock"));

        mvc.perform(patch("/api/v1/products/DRY-003/sale").header("Authorization", tokenOf(NADIA))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"channel\":\"HTGO\",\"onSale\":true}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("OUT_OF_STOCK"));
    }

    @Test
    void missingFieldsGive400() throws Exception {
        mvc.perform(patch("/api/v1/products/DRY-001/sale").header("Authorization", tokenOf(NADIA))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"channel\":\"GK\"}"))
                .andExpect(status().isBadRequest());
    }
}
