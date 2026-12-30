package com.modhub.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import static org.junit.jupiter.api.Assertions.*;

class PublicRateLimitFilterTests {
    @Test void loginLimitIsPerIpAndIgnoresClientSuppliedForwardedHeader() throws Exception {
        var filter = new PublicRateLimitFilter();
        for (int i = 0; i < 11; i++) {
            var request = new MockHttpServletRequest("POST", "/login");
            request.setServletPath("/login");
            request.setRemoteAddr("192.0.2.5");
            request.addHeader("X-Forwarded-For", "192.0.2." + (10 + i));
            var response = new MockHttpServletResponse();
            filter.doFilter(request, response, (req, res) -> {});
            assertEquals(i < 10 ? 200 : 429, response.getStatus());
        }
        var request = new MockHttpServletRequest("POST", "/login");
        request.setServletPath("/login");
        request.setRemoteAddr("192.0.2.6");
        var response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> {});
        assertEquals(200, response.getStatus());
    }
}
