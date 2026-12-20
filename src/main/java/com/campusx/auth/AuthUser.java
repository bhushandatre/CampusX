package com.campusx.auth;

import com.campusx.user.Role;

/**
 * The authenticated caller, rebuilt from the JWT on every request (no DB lookup, no session).
 * Controllers receive it with @AuthenticationPrincipal AuthUser user.
 */
public record AuthUser(Long id, String email, Role role) {
}
