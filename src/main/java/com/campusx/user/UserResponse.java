package com.campusx.user;

import java.time.Instant;

public record UserResponse(Long id, String email, String name, Role role, Instant createdAt, boolean emailAlerts,
                           Double ratingAverage, int ratingCount) {

    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getName(), user.getRole(), user.getCreatedAt(),
                user.isEmailAlerts(), user.getRatingAverage(), user.getRatingCount());
    }
}
