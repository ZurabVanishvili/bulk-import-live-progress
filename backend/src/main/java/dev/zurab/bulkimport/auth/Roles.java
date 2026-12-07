package dev.zurab.bulkimport.auth;

import org.springframework.security.core.Authentication;

public final class Roles {

    public static final String ADMIN = "ROLE_ADMIN";

    private Roles() {
    }

    public static boolean isAdmin(Authentication authentication) {
        return authentication.getAuthorities().stream().anyMatch(a -> ADMIN.equals(a.getAuthority()));
    }
}
