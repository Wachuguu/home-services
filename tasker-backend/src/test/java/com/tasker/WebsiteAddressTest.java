package com.tasker;

import com.tasker.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.TestPropertySource;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** SYS-06: only our own website addresses may use the API from a browser. */
@TestPropertySource(properties = "app.web.allowed-origins=https://app.example.co.ke")
class WebsiteAddressTest extends IntegrationTest {

    @Test
    void ourWebsiteMayLogIn() throws Exception {
        mvc.perform(options("/api/v1/auth/login").header("Origin", "https://app.example.co.ke")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://app.example.co.ke"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://evil.example", "http://app.example.co.ke",
            "https://app.example.co.ke.evil.example", "null"})
    void anyOtherWebsiteIsRefused(String origin) throws Exception {
        mvc.perform(options("/api/v1/auth/login").header("Origin", origin)
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
