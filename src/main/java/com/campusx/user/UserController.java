package com.campusx.user;

import com.campusx.auth.AuthUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
@Tag(name = "Users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    /** @AuthenticationPrincipal injects the AuthUser that JwtAuthenticationFilter put in the SecurityContext. */
    public record PreferencesRequest(@NotNull Boolean emailAlerts) {
    }

    /** Email alert opt-out (95%+ match emails and reminder emails). */
    @PatchMapping("/me")
    public UserResponse updatePreferences(@AuthenticationPrincipal AuthUser user,
                                          @Valid @RequestBody PreferencesRequest request) {
        return userService.updatePreferences(user.id(), request.emailAlerts());
    }

    @GetMapping("/me")
    public UserResponse me(@AuthenticationPrincipal AuthUser user) {
        return userService.getProfile(user.id());
    }
}
