package dev.zurab.bulkimport.auth;

import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Login and logout are handled by Spring Security filters; see {@code SecurityConfig}. */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    @GetMapping("/me")
    public CurrentUserResponse me(Authentication authentication) {
        return CurrentUserResponse.from(authentication);
    }

    /**
     * Returns a XOR-masked CSRF token. The SPA needs it for the STOMP CONNECT frame, where Spring Security
     * expects the masked form; plain HTTP requests use the raw value from the {@code XSRF-TOKEN} cookie.
     */
    @GetMapping("/csrf")
    public CsrfTokenResponse csrf(CsrfToken token) {
        return new CsrfTokenResponse(token.getHeaderName(), token.getToken());
    }

    public record CsrfTokenResponse(String headerName, String token) {
    }
}
