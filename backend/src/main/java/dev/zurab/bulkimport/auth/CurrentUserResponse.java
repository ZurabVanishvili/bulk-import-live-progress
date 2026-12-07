package dev.zurab.bulkimport.auth;

import java.util.List;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

public record CurrentUserResponse(String username, List<String> roles) {

    public static CurrentUserResponse from(Authentication authentication) {
        List<String> roles = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .map(a -> a.startsWith("ROLE_") ? a.substring(5) : a)
                .sorted()
                .toList();
        return new CurrentUserResponse(authentication.getName(), roles);
    }
}
