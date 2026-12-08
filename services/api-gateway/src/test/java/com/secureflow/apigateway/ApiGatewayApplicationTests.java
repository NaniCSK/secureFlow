package com.secureflow.apigateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "jwt.secret=test-secret-for-secureflow-gateway-tests-abcdefghijklmnopqrstuvwxyz-1234567890")
@AutoConfigureMockMvc
class ApiGatewayApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void contextLoads() {
    }

    @Test
    void protectedEndpointWithoutJwtReturns401() throws Exception {
        mockMvc.perform(
                get("/api/auth/me")
        ).andExpect(
                status().isUnauthorized()
        );
    }

    @Test
    void protectedEndpointWithInvalidJwtReturns401() throws Exception {
        mockMvc.perform(
                get("/api/auth/me")
                        .header(
                                "Authorization",
                                "Bearer invalid.jwt.token"
                        )
        ).andExpect(
                status().isUnauthorized()
        );
    }

    // A valid token reaching the service is covered end-to-end (against a stub service) in GatewayProxyTest.
}
