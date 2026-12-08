package com.secureflow.apigateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;

class RateLimitFilterTest {

    private static MockHttpServletRequest request(String remoteAddr, String forwardedFor) {
        MockHttpServletRequest r = new MockHttpServletRequest("GET", "/api/projects");
        r.setRemoteAddr(remoteAddr);
        if (forwardedFor != null) {
            r.addHeader("X-Forwarded-For", forwardedFor);
        }
        return r;
    }

    private static int call(RateLimitFilter filter, MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    void limitIsEnforcedPerClient() throws Exception {
        RateLimitFilter filter = new RateLimitFilter(3, false);

        for (int i = 0; i < 3; i++) {
            assertEquals(200, call(filter, request("10.0.0.1", null)));
        }
        assertEquals(429, call(filter, request("10.0.0.1", null)));
        assertEquals(200, call(filter, request("10.0.0.2", null)), "other clients are not affected");
    }

    @Test
    void fakeForwardedForCannotDodgeTheLimit() throws Exception {
        // Regression: the first X-Forwarded-For entry (client-controlled) used to be the key.
        RateLimitFilter filter = new RateLimitFilter(3, false);

        for (int i = 0; i < 3; i++) {
            call(filter, request("10.0.0.1", "1.2.3." + i));
        }
        assertEquals(429, call(filter, request("10.0.0.1", "9.9.9.9")));
    }

    @Test
    void behindTrustedProxyTheLastHopIsTheClient() {
        RateLimitFilter filter = new RateLimitFilter(3, true);

        // nginx appends the address it saw; whatever the client sent comes before it
        assertEquals("203.0.113.7", filter.getClientIp(request("172.18.0.5", "6.6.6.6, 203.0.113.7")));
        assertEquals("172.18.0.5", filter.getClientIp(request("172.18.0.5", null)));
    }

    @Test
    void withoutTrustTheConnectionAddressIsUsed() {
        RateLimitFilter filter = new RateLimitFilter(3, false);

        assertEquals("10.0.0.1", filter.getClientIp(request("10.0.0.1", "6.6.6.6")));
    }
}
