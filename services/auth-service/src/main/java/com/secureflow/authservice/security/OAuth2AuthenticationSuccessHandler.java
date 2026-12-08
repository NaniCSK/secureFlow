package com.secureflow.authservice.security;

import com.secureflow.authservice.dto.LoginResponse;
import com.secureflow.authservice.service.AuthService;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

// After Google/Keycloak login: issue SecureFlow tokens and send the browser back to the Angular app.
@Component
public class OAuth2AuthenticationSuccessHandler
        implements AuthenticationSuccessHandler {

    private final AuthService authService;
    private final String frontendUrl;

    public OAuth2AuthenticationSuccessHandler(
            AuthService authService,
            @Value("${app.frontend-url:http://localhost:4200}") String frontendUrl
    ) {
        this.authService = authService;
        this.frontendUrl = frontendUrl;
    }

    @Override
    public void onAuthenticationSuccess(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication
    ) throws IOException, ServletException {

        OAuth2User oauth2User =
                (OAuth2User) authentication.getPrincipal();

        OAuth2AuthenticationToken oauth2AuthenticationToken =
                (OAuth2AuthenticationToken) authentication;

        String provider =
                oauth2AuthenticationToken.getAuthorizedClientRegistrationId();

        String email = oauth2User.getAttribute("email");
        String name = oauth2User.getAttribute("name");
        String providerId = oauth2User.getAttribute("sub");

        LoginResponse loginResponse =
                authService.oauth2Login(
                        provider,
                        email,
                        name,
                        providerId
                );

        // The app uses JWTs, not this login session: drop it.
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }

        // Tokens go in the URL fragment (#...): browsers never send the fragment to a server,
        // so the tokens don't appear in server or proxy logs. The Angular callback page reads
        // them and immediately removes them from the address bar.
        response.sendRedirect(frontendUrl + "/auth/callback"
                + "#accessToken=" + encode(loginResponse.getAccessToken())
                + "&refreshToken=" + encode(loginResponse.getRefreshToken()));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
